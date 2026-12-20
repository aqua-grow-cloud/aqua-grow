-- Copies the operator's suppliers, feed orders and feed stock from the api's tables (schema public) into the
-- warehouse (schema warehouse). Run it once with psql, against the shared database, after the warehouse has
-- started at least once (its changelog creates the tables):
--
--   psql "$DATABASE_URL" -v operator=<operator tenant id> -f scripts/warehouse-copy.sql
--   psql "$DATABASE_URL" -v operator=<operator tenant id> -v source_tz=Africa/Johannesburg -f scripts/warehouse-copy.sql
--
-- operator   the tenant id that owns the records, the same value as the warehouse's WAREHOUSE_OPERATOR_TENANT_ID.
-- source_tz  the zone the api wrote its times in (default UTC). The api stores LocalDateTime.now() in columns
--            without a zone, so the times are the api JVM's local time. The api image sets no TZ, so the JVM
--            runs in UTC; pass another zone only if the api's pod sets TZ or -Duser.timezone.
--
-- What it does:
--   * Everything runs in one transaction on one snapshot of the api's tables: it copies all or nothing.
--   * It stops, copying nothing, if any of the operator's stock rows has a unit other than kg, or a feed type's
--     stock adds up to less than zero.
--   * Suppliers and orders keep their ids. Copied rows get version 0. Orders keep their status and payment status
--     and have no price per kg (the api recorded none).
--   * Stock rows whose feed types differ only in case or surrounding spaces become one stock item: their stock is
--     added up, the larger threshold is kept, and the name is spelled as in the row updated first. Each new item
--     gets one ADJUSTMENT movement for its opening stock. Items have no selling price, so nothing can be drawn
--     until the operator sets one.
--   * It only adds rows the warehouse does not have yet: a supplier or order by id, a stock item by feed type.
--     It never changes a row already in the warehouse, so a second run adds only what is new in the api and
--     leaves everything the operator has changed since. Running it twice is safe. A supplier or order the
--     operator deleted in the warehouse comes back on a second run.
--   * Stock of a feed type the warehouse already has an item for is not copied, nor added to that item. The
--     script lists each such feed type at the end under STOCK NOT COPIED, with its kg in Aqua Grow and in the
--     warehouse, for the operator to settle with a stock adjustment.

\set ON_ERROR_STOP on

\if :{?operator}
\else
    \echo 'Usage: psql <database> -v operator=<operator tenant id> [-v source_tz=<zone>] -f scripts/warehouse-copy.sql'
    DO $$ BEGIN RAISE EXCEPTION 'The operator tenant id is missing: pass -v operator=<tenant id>'; END $$;
\endif
\if :{?source_tz}
\else
    \set source_tz UTC
\endif

BEGIN ISOLATION LEVEL REPEATABLE READ;

SELECT set_config('warehouse_copy.operator', :'operator', true) AS operator,
       -- Refuses an unknown zone here, before anything is copied
       set_config('warehouse_copy.source_tz', :'source_tz', true) AS source_tz,
       now() AT TIME ZONE :'source_tz' AS now_in_source_tz;

DO $$
DECLARE
    operator text := current_setting('warehouse_copy.operator');
    problem text;
BEGIN
    IF btrim(operator) = '' THEN
        RAISE EXCEPTION 'The operator tenant id is empty';
    END IF;

    SELECT string_agg(format('%s (%s)', feed_type, unit), ', ' ORDER BY feed_type) INTO problem
    FROM public.feed_stock
    WHERE tenant_id = operator AND lower(btrim(unit)) <> 'kg';
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'Only stock in kg can be copied. Convert these rows to kg first: %', problem;
    END IF;

    SELECT string_agg(format('%s (%s kg)', feed_type, on_hand), ', ' ORDER BY feed_type) INTO problem
    FROM (SELECT min(btrim(feed_type, E' \t\r\n')) AS feed_type, sum(round(current_stock::numeric, 3)) AS on_hand
          FROM public.feed_stock
          WHERE tenant_id = operator
          GROUP BY lower(btrim(feed_type, E' \t\r\n'))) stock
    WHERE on_hand < 0;
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'Stock cannot be below zero in the warehouse. Correct these feed types first: %', problem;
    END IF;

    SELECT string_agg(DISTINCT format('%s/%s', status, payment_status), ', ') INTO problem
    FROM public.feed_orders
    WHERE tenant_id = operator
      AND (status NOT IN ('PENDING', 'CONFIRMED', 'RECEIVED', 'CANCELLED')
           OR payment_status NOT IN ('UNPAID', 'PAID', 'PARTIAL'));
    IF problem IS NOT NULL THEN
        RAISE EXCEPTION 'Orders have a status the warehouse does not know: %', problem;
    END IF;
END $$;

-- Suppliers, and the feed types of each supplier this run adds
WITH copied AS (
    INSERT INTO warehouse.suppliers (id, tenant_id, name, phone, whatsapp_number, email, address, external_id,
                                     order_template, created_at, updated_at, version)
    SELECT s.id, s.tenant_id, s.name, s.phone, s.whatsapp_number, s.email, s.address, s.external_id,
           s.order_template, s.created_at AT TIME ZONE :'source_tz', s.updated_at AT TIME ZONE :'source_tz', 0
    FROM public.suppliers s
    WHERE s.tenant_id = :'operator'
    ON CONFLICT (id) DO NOTHING
    RETURNING id
)
INSERT INTO warehouse.supplier_feed_types (supplier_id, feed_type)
SELECT t.supplier_id, t.feed_type
FROM public.supplier_feed_types t
JOIN copied c ON c.id = t.supplier_id;

-- Orders, as they stand
INSERT INTO warehouse.purchase_orders (id, tenant_id, supplier_id, feed_type, quantity, price_per_kg, status,
                                       payment_status, order_date, confirmation_date, received_date, notes, version)
SELECT o.id, o.tenant_id, o.supplier_id, o.feed_type, round(o.quantity::numeric, 3), NULL, o.status,
       o.payment_status, o.order_date AT TIME ZONE :'source_tz', o.confirmation_date AT TIME ZONE :'source_tz',
       o.received_date AT TIME ZONE :'source_tz', o.notes, 0
FROM public.feed_orders o
WHERE o.tenant_id = :'operator'
ON CONFLICT (id) DO NOTHING;

-- Stock: one item per feed type, compared trimmed and case-insensitively, with its opening movement
CREATE TEMP TABLE copy_stock_source AS
SELECT lower(btrim(feed_type, E' \t\r\n')) AS feed_key,
       (array_agg(btrim(feed_type, E' \t\r\n') ORDER BY last_updated NULLS LAST, id))[1] AS feed_type,
       sum(round(current_stock::numeric, 3)) AS on_hand_kg,
       round(max(threshold)::numeric, 3) AS threshold
FROM public.feed_stock
WHERE tenant_id = :'operator'
GROUP BY 1;

CREATE TEMP TABLE copy_stock_copied (feed_key text PRIMARY KEY);

WITH items AS (
    INSERT INTO warehouse.stock_items (id, tenant_id, feed_type, feed_key, on_hand_kg, selling_price, threshold,
                                       version)
    SELECT gen_random_uuid()::text, :'operator', feed_type, feed_key, on_hand_kg, NULL, threshold, 0
    FROM copy_stock_source
    ON CONFLICT (feed_key) DO NOTHING
    RETURNING id, feed_type, feed_key, on_hand_kg
),
opening AS (
    INSERT INTO warehouse.stock_movements (id, tenant_id, stock_item_id, feed_type, delta_kg, balance_kg, type,
                                           reference, created_at)
    SELECT gen_random_uuid()::text, :'operator', id, feed_type, on_hand_kg, on_hand_kg, 'ADJUSTMENT',
           'Opening stock copied from Aqua Grow', now()
    FROM items
    WHERE on_hand_kg <> 0
)
INSERT INTO copy_stock_copied (feed_key)
SELECT feed_key FROM items;

COMMIT;

\echo 'Copied. The operator''s rows now in the warehouse:'
SELECT (SELECT count(*) FROM warehouse.suppliers WHERE tenant_id = :'operator') AS suppliers,
       (SELECT count(*) FROM warehouse.purchase_orders WHERE tenant_id = :'operator') AS purchase_orders,
       (SELECT count(*) FROM warehouse.stock_items WHERE tenant_id = :'operator') AS stock_items,
       (SELECT count(*) FROM warehouse.stock_items
        WHERE tenant_id = :'operator' AND selling_price IS NULL) AS stock_items_without_selling_price;

-- Stock the warehouse already had an item for is not copied, and not added to that item: nobody can tell from here
-- whether the operator's count there already includes it. Report each, for the operator to settle by hand.
SELECT EXISTS (SELECT 1 FROM copy_stock_source s
               WHERE NOT EXISTS (SELECT 1 FROM copy_stock_copied c WHERE c.feed_key = s.feed_key)) AS stock_skipped
\gset
\if :stock_skipped
    \echo ''
    \echo 'STOCK NOT COPIED: the warehouse already had these feed types, so their stock in Aqua Grow (api_kg) was'
    \echo 'not copied and was not added to the warehouse''s stock (warehouse_kg). Count each and correct the'
    \echo 'warehouse with a stock adjustment if needed. On a second run this lists every feed type copied before.'
    SELECT s.feed_type, s.on_hand_kg AS api_kg, i.on_hand_kg AS warehouse_kg
    FROM copy_stock_source s
    JOIN warehouse.stock_items i ON i.feed_key = s.feed_key
    WHERE NOT EXISTS (SELECT 1 FROM copy_stock_copied c WHERE c.feed_key = s.feed_key)
    ORDER BY s.feed_type;
\endif
