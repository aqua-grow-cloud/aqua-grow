-- Copies every farm's expenses, employees and salary payments from the api's tables (schema public) into finance
-- (schema finance). Run it with psql as the user aquagrow_finance, after finance has started at least once (its
-- changelog creates the tables) and after the api was told to stop writing money (FINANCE_OWNS_MONEY=true):
--
--   psql "$FINANCE_DATABASE_URL" -v time_zone=Asia/Kolkata -f scripts/finance-copy.sql
--
-- time_zone  the farms' time zone, the same value as finance's FINANCE_TIME_ZONE. It decides what today is.
--
-- What it does:
--   * Everything runs in one transaction on one snapshot of the api's tables: it copies all or nothing.
--   * It stops, copying nothing, and lists the ids if an expense has no date, a salary payment no month, an amount has
--     more than two decimals or is no number, a worker has a salary or advance below zero, or a payment is to
--     another farm's worker.
--   * Expenses keep their id, date, amount and three labels. The labels give a type and, where the category was really a
--     payment method, that method. Each is paid in full on its own date, except those labelled "Not Paid".
--     Marked for review: no type found, "Not Paid", no amount (copied as 0), a date still to come, and a batch that no
--     longer exists.
--   * Employees keep their id. An advance still owed becomes an advance from before the switchover. The api recorded
--     no last working day, so an inactive worker gets one: the end of the last month they were paid for, but at least the
--     end of the month before last, so that nobody is asked to pay them.
--   * Salary payments become pay slips that cover their month. They create no expense: the farms entered that cost
--     among the expenses. A worker who no longer exists is copied as "Unknown worker".
--     The api filed each payment under the month it was made in, not the month worked. So one made up to the 15th is
--     taken for the month before, and listed. To give a payment another month, set salary_payments.month before the
--     copy: a month that is not the one of its date is kept. After the copy, cancel the slip in finance.
--   * It only adds what finance does not have yet, by id. A second run changes nothing that is already there and
--     adds the records the api got since.
--   * It ends by comparing the old and the copied totals: expenses per farm, batch and month, and pay
--     and advances per farm. Any difference stops it, copying nothing, also when an old amount, date or batch was
--     changed or a record deleted after an earlier copy. Changed labels are not noticed, nor changes that cancel out.
--   * Then it lists what the farms should look at.

\set ON_ERROR_STOP on

\if :{?time_zone}
\else
    \echo 'Usage: psql <database> -v time_zone=<the farms'' time zone> -f scripts/finance-copy.sql'
    DO $$ BEGIN RAISE EXCEPTION 'The time zone is missing: pass -v time_zone=<zone>'; END $$;
\endif

BEGIN ISOLATION LEVEL REPEATABLE READ;

-- How finance shows who made these records, and how this script knows them again
\set copier 'Copied from the farm app'

-- Refuses an unknown zone here, before anything is copied
CREATE TEMP TABLE copy_day ON COMMIT DROP AS SELECT (now() AT TIME ZONE :'time_zone')::date AS today;

-- --- What cannot be copied ---

-- Not a number, endless, too large for finance, or with a part of a paisa. NaN is greater than every number.
CREATE FUNCTION pg_temp.not_money(amount float8) RETURNS boolean LANGUAGE sql IMMUTABLE AS
$$ SELECT CASE WHEN abs(amount) >= 1e12 THEN true ELSE amount::numeric <> round(amount::numeric, 2) END $$;

DO $$
DECLARE
    problems text;
BEGIN
    SELECT string_agg(problem || ': ' || ids, E'\n' ORDER BY problem) INTO problems
    FROM (SELECT problem, string_agg(id, ', ' ORDER BY id) AS ids
          FROM (SELECT 'Expenses with no date' AS problem, id FROM public.expenditures WHERE date IS NULL
                UNION ALL
                SELECT 'Expenses whose amount is not in whole paise', id FROM public.expenditures
                WHERE pg_temp.not_money(amount)
                UNION ALL
                SELECT 'Employees whose salary or advance is not in whole paise', id FROM public.employees
                WHERE pg_temp.not_money(salary) OR pg_temp.not_money(advance_taken)
                UNION ALL
                SELECT 'Employees with a salary or advance below zero', id FROM public.employees
                WHERE salary < 0 OR advance_taken < 0
                UNION ALL
                SELECT 'Salary payments that are not in whole paise', id FROM public.salary_payments
                WHERE pg_temp.not_money(base_salary) OR pg_temp.not_money(bonus)
                   OR pg_temp.not_money(advance_deduction)
                UNION ALL
                SELECT 'Salary payments with no month', id FROM public.salary_payments
                WHERE coalesce(btrim(month), '') !~ '^\d{4}-(0[1-9]|1[0-2])$'
                  AND (date IS NULL OR btrim(month) <> '')
                UNION ALL
                SELECT 'Salary payments to another farm''s employee', p.id
                FROM public.salary_payments p JOIN public.employees e ON e.id = p.employee_id
                WHERE e.tenant_id <> p.tenant_id
                UNION ALL
                SELECT 'Salary payments to another farm''s employee', p.id
                FROM public.salary_payments p
                WHERE EXISTS (SELECT 1 FROM public.salary_payments o
                              WHERE o.employee_id = p.employee_id AND o.tenant_id <> p.tenant_id)
                  AND NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id = p.employee_id)) found
          GROUP BY problem) grouped;
    IF problems IS NOT NULL THEN
        RAISE EXCEPTION E'Nothing was copied. Correct these records first.\n%', problems;
    END IF;
END $$;

-- --- Expenses ---

CREATE TEMP TABLE copy_expenses ON COMMIT DROP AS
WITH labelled AS (
    SELECT x.*,
           lower(btrim(coalesce(macro_investment, ''), E' \t\r\n')) AS macro,
           lower(btrim(coalesce(category, ''), E' \t\r\n')) AS cat,
           lower(btrim(coalesce(sub_type, ''), E' \t\r\n')) AS sub
    FROM public.expenditures x
),
typed AS (
    -- The first match wins
    SELECT l.*,
           CASE
               WHEN macro = 'lease' THEN 'LEASE'
               WHEN macro = 'advance' OR sub = 'employee_advance' THEN 'EMPLOYEE_ADVANCE'
               WHEN macro = 'salary' OR cat = 'salary' OR sub IN ('salary', 'monthly salary', 'weekly salary')
                   THEN 'SALARY'
               WHEN macro = 'harvesting' OR cat = 'harvest' OR sub = 'yeild_catch' THEN 'HARVEST'
               WHEN cat LIKE '%transport%' OR sub LIKE '%transport%' THEN 'TRANSPORT'
               WHEN cat LIKE '%seed%' OR sub LIKE '%seed%' OR sub = 'fingerlings' THEN 'SEED'
               WHEN macro IN ('feed', 'tavudu') OR cat = 'feed' OR sub IN ('feed', 'feed_chakka', 'pellets') THEN 'FEED'
               WHEN cat LIKE '%medicine%' OR sub LIKE '%medicine%' OR sub IN ('disinfection', 'potasium')
                   THEN 'MEDICINE'
               WHEN cat IN ('power', 'current', 'electricity') OR sub LIKE '%electricity%' OR sub LIKE '%eletricity%'
                   OR sub LIKE '%current bill%' THEN 'POWER'
               WHEN cat = 'water' THEN 'WATER'
               WHEN cat = 'equipment' OR sub IN ('areator', 'areators', 'boat') THEN 'EQUIPMENT'
               WHEN cat = 'maintenance' OR macro = 'maintenance' OR sub LIKE '%repair%' THEN 'REPAIRS'
               ELSE 'OTHER'
           END AS type,
           CASE cat
               WHEN 'phonepay' THEN 'UPI'
               WHEN 'cash' THEN 'CASH'
               WHEN 'account transfer' THEN 'BANK'
               ELSE 'OTHER'
           END AS method,
           'not paid' IN (macro, cat, sub) AS unpaid
    FROM labelled l
)
SELECT t.id, t.tenant_id, t.date, t.type, t.method, t.unpaid, t.description, t.macro_investment, t.category, t.sub_type,
       coalesce(t.amount, 0)::numeric(14, 2) AS amount,
       nullif(btrim(t.sub_type, E' \t\r\n'), '') AS detail,
       nullif(t.batch_id, '') AS batch_id,
       CASE WHEN nullif(t.batch_id, '') IS NOT NULL
            THEN coalesce(nullif(btrim(b.name), ''), 'Unknown batch') END AS batch_name,
       t.type = 'OTHER' OR t.unpaid OR t.amount IS NULL OR t.date > d.today
           OR (nullif(t.batch_id, '') IS NOT NULL AND b.id IS NULL) AS needs_review
FROM typed t
CROSS JOIN copy_day d
LEFT JOIN public.batches b ON b.id = t.batch_id AND b.tenant_id = t.tenant_id;

WITH added AS (
    INSERT INTO finance.expenses (id, tenant_id, expense_date, type, detail, amount, description, batch_id, batch_name,
                                  source, recovered_amount, needs_review, legacy_macro, legacy_category,
                                  legacy_sub_type, created_at, created_by, version)
    SELECT id, tenant_id, date, type, detail, amount, description, batch_id, batch_name,
           'IMPORT', 0, needs_review, macro_investment, category, sub_type, now(), :'copier', 0
    FROM copy_expenses
    ON CONFLICT (id) DO NOTHING
    RETURNING id
)
INSERT INTO finance.payments (id, tenant_id, expense_id, payment_date, method, amount, created_at, created_by, version)
SELECT gen_random_uuid()::text, c.tenant_id, c.id, c.date, c.method, c.amount, now(), :'copier', 0
FROM copy_expenses c
JOIN added USING (id)
WHERE NOT c.unpaid AND c.amount <> 0;

-- --- Pay ---

CREATE TEMP TABLE copy_slips ON COMMIT DROP AS
SELECT id, tenant_id, employee_id, date,
       CASE WHEN btrim(month) <> '' AND btrim(month) IS DISTINCT FROM to_char(date, 'YYYY-MM')
                THEN to_date(btrim(month), 'YYYY-MM')
            WHEN extract(day FROM date) <= 15 THEN (date_trunc('month', date) - interval '1 month')::date
            ELSE date_trunc('month', date)::date END AS month,
       coalesce(btrim(month), '') IN ('', to_char(date, 'YYYY-MM')) AND extract(day FROM date) <= 15 AS paid_early,
       coalesce(base_salary, 0)::numeric(14, 2) AS base,
       coalesce(bonus, 0)::numeric(14, 2) AS bonus,
       coalesce(advance_deduction, 0)::numeric(14, 2) AS recovered
FROM public.salary_payments;

CREATE TEMP TABLE copy_workers ON COMMIT DROP AS
WITH paid AS (
    SELECT employee_id, tenant_id, (max(month) + interval '1 month - 1 day')::date AS until,
           (array_agg(base ORDER BY month DESC, date DESC NULLS LAST, id))[1] AS last_base
    FROM copy_slips
    GROUP BY employee_id, tenant_id
),
workers AS (
    SELECT id, tenant_id, coalesce(nullif(btrim(name), ''), 'Unknown worker') AS name, role,
           coalesce(salary, 0)::numeric(14, 2) AS monthly_salary, joined_date AS joined_on,
           nullif(btrim(whatsapp_number), '') AS whatsapp_number,
           coalesce(advance_taken, 0)::numeric(14, 2) AS advance,
           lower(btrim(coalesce(status, ''))) = 'inactive' AS gone
    FROM public.employees
    UNION ALL
    SELECT p.employee_id, p.tenant_id, 'Unknown worker', NULL, greatest(p.last_base, 0), NULL, NULL, 0, true
    FROM paid p
    WHERE NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id = p.employee_id)
)
SELECT w.*,
       -- greatest() skips what is not known
       CASE WHEN w.gone THEN greatest((date_trunc('month', d.today) - interval '1 month 1 day')::date, p.until,
                                      w.joined_on) END AS left_on
FROM workers w
CROSS JOIN copy_day d
LEFT JOIN paid p ON p.employee_id = w.id AND p.tenant_id = w.tenant_id;

WITH added AS (
    INSERT INTO finance.employees (id, tenant_id, name, role, monthly_salary, joined_on, left_on, whatsapp_number,
                                   created_at, created_by, version)
    SELECT id, tenant_id, name, role, monthly_salary, joined_on, left_on, whatsapp_number, now(), :'copier', 0
    FROM copy_workers
    ON CONFLICT (id) DO NOTHING
    RETURNING id
)
INSERT INTO finance.advances (id, tenant_id, employee_id, kind, amount, advance_date, pre_switchover, created_at,
                              created_by, version)
SELECT gen_random_uuid()::text, w.tenant_id, w.id, 'GIVEN', w.advance, d.today, true, now(), :'copier', 0
FROM copy_workers w
JOIN added USING (id)
CROSS JOIN copy_day d
WHERE w.advance <> 0;

WITH added AS (
    INSERT INTO finance.payslips (id, tenant_id, employee_id, month, base, bonus, recovered, created_at, created_by,
                                  version)
    SELECT id, tenant_id, employee_id, month, base, bonus, recovered, now(), :'copier', 0
    FROM copy_slips
    ON CONFLICT (id) DO NOTHING
    RETURNING id
)
INSERT INTO finance.work_coverage (id, tenant_id, employee_id, month, source_id, version)
SELECT gen_random_uuid()::text, s.tenant_id, s.employee_id, s.month, s.id, 0
FROM copy_slips s
JOIN added USING (id)
ORDER BY s.date NULLS LAST, s.id
ON CONFLICT (tenant_id, employee_id, month) DO NOTHING;

-- --- Old and new must be equal ---

CREATE TEMP TABLE copy_differences ON COMMIT DROP AS
WITH old AS (
    SELECT 'expenses' AS what, tenant_id, coalesce(nullif(batch_id, ''), 'no batch') AS batch,
           to_char(date, 'YYYY-MM') AS month, count(*) AS records, sum(coalesce(amount::numeric, 0)) AS total
    FROM public.expenditures
    GROUP BY 2, 3, 4
    UNION ALL
    SELECT 'pay', tenant_id, '', '', count(*),
           sum(coalesce(base_salary::numeric, 0) + coalesce(bonus::numeric, 0)
               - coalesce(advance_deduction::numeric, 0))
    FROM public.salary_payments
    GROUP BY 2
    UNION ALL
    SELECT 'advances', tenant_id, '', '', count(*), sum(advance_taken::numeric)
    FROM public.employees
    WHERE advance_taken <> 0
    GROUP BY 2
),
new AS (
    SELECT 'expenses' AS what, tenant_id, coalesce(batch_id, 'no batch') AS batch,
           to_char(expense_date, 'YYYY-MM') AS month, count(*) AS records, sum(amount) AS total
    FROM finance.expenses
    WHERE created_by = :'copier'
    GROUP BY 2, 3, 4
    UNION ALL
    SELECT 'pay', tenant_id, '', '', count(*), sum(base + bonus - recovered)
    FROM finance.payslips
    WHERE created_by = :'copier'
    GROUP BY 2
    UNION ALL
    SELECT 'advances', tenant_id, '', '', count(*), sum(amount)
    FROM finance.advances
    WHERE created_by = :'copier'
    GROUP BY 2
)
SELECT what, tenant_id, batch, month, old.records AS old_records, old.total AS old_total, new.records AS new_records,
       new.total AS new_total
FROM old
FULL JOIN new USING (what, tenant_id, batch, month)
WHERE (old.records, old.total) IS DISTINCT FROM (new.records, new.total);

DO $$
DECLARE
    differences text;
BEGIN
    SELECT string_agg(format('%s, farm %s%s%s: old %s in %s records, copied %s in %s records', what, tenant_id,
                             CASE WHEN batch <> '' THEN ', batch ' || batch END,
                             CASE WHEN month <> '' THEN ', ' || month END,
                             coalesce(old_total, 0), coalesce(old_records, 0),
                             coalesce(new_total, 0), coalesce(new_records, 0)),
                      E'\n' ORDER BY what, tenant_id, batch, month) INTO differences
    FROM copy_differences;
    IF differences IS NOT NULL THEN
        RAISE EXCEPTION E'Nothing was copied: the totals differ. Were old records changed after an earlier copy?\n%',
            differences;
    END IF;
END $$;

-- --- What the farms should look at ---

\echo 'Old and copied totals are equal. Copied, per farm:'
SELECT tenant_id AS farm, count(*) AS expenses, sum(amount) AS total, count(*) FILTER (WHERE unpaid) AS not_paid,
       count(*) FILTER (WHERE needs_review) AS needing_review
FROM copy_expenses GROUP BY 1 ORDER BY 1;

SELECT tenant_id AS farm, count(*) AS workers, sum(advance) AS advances_owed,
       (SELECT count(*) FROM copy_slips s WHERE s.tenant_id = w.tenant_id) AS pay_slips
FROM copy_workers w GROUP BY 1 ORDER BY 1;

\echo 'EXPENSES TO REVIEW, by their old labels:'
SELECT tenant_id AS farm, macro_investment, category, sub_type, type, count(*) AS records, sum(amount) AS total
FROM copy_expenses WHERE needs_review GROUP BY 1, 2, 3, 4, 5 ORDER BY 1, 2, 3, 4;

\echo 'LAST WORKING DAY made up by this script, to be corrected in finance where it is known:'
SELECT tenant_id AS farm, name, id, left_on FROM copy_workers WHERE gone ORDER BY 1, 2, 3;

\echo 'PAID EARLY IN A MONTH, so taken for the month before. If that is wrong, cancel the slip in finance:'
SELECT s.tenant_id AS farm, w.name, s.date AS paid_on, to_char(s.month, 'YYYY-MM') AS month, s.base + s.bonus AS pay, s.id
FROM copy_slips s
JOIN copy_workers w ON w.id = s.employee_id
WHERE s.paid_early
ORDER BY 1, 3, 2;

\echo 'NO SALARY EXPENSE in the month of these salary payments or the next, so their cost may be missing:'
SELECT s.tenant_id AS farm, w.name, to_char(s.month, 'YYYY-MM') AS month, s.base + s.bonus AS pay, s.id
FROM copy_slips s
JOIN copy_workers w ON w.id = s.employee_id
WHERE NOT EXISTS (SELECT 1 FROM copy_expenses e
                  WHERE e.tenant_id = s.tenant_id AND e.type = 'SALARY'
                    AND e.date >= s.month AND e.date < s.month + interval '2 months')
ORDER BY 1, 3, 2;

\echo 'PAID MORE THAN ONCE for the same month:'
SELECT s.tenant_id AS farm, w.name, to_char(s.month, 'YYYY-MM') AS month, s.base + s.bonus AS pay, s.id
FROM copy_slips s
JOIN copy_workers w ON w.id = s.employee_id
JOIN finance.work_coverage c ON c.tenant_id = s.tenant_id AND c.employee_id = s.employee_id AND c.month = s.month
WHERE c.source_id <> s.id
ORDER BY 1, 3, 2;

COMMIT;
\echo 'Done.'
