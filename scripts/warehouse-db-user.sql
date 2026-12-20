-- Creates the warehouse's database user and the rights it needs, in the api's database. Run it once, before the
-- warehouse first starts, as the api's database user: the owner of the database and of the api's tables, with
-- CREATEROLE (a superuser works too):
--
--   psql "$DATABASE_URL" -v warehouse_password=<from the secret> -f scripts/warehouse-db-user.sql
--
-- The warehouse user then
--   * owns the schema warehouse, where its changelog creates every table;
--   * may create tables in public, for its two Liquibase bookkeeping tables (warehouse_databasechangelog and
--     warehouse_databasechangeloglock), and nothing more there;
--   * may read, never change, the four api tables that scripts/warehouse-copy.sql copies from, so the copy runs as
--     the warehouse user. Revoke that afterwards with:
--       REVOKE SELECT ON public.suppliers, public.supplier_feed_types, public.feed_orders, public.feed_stock
--           FROM aquagrow_warehouse;

\set ON_ERROR_STOP on

\if :{?warehouse_password}
\else
    \echo 'Usage: psql <database> -v warehouse_password=<password> -f scripts/warehouse-db-user.sql'
    DO $$ BEGIN RAISE EXCEPTION 'The warehouse user''s password is missing: pass -v warehouse_password=<password>'; END $$;
\endif

BEGIN;

CREATE ROLE aquagrow_warehouse LOGIN PASSWORD :'warehouse_password';

-- PostgreSQL 15: a user who is not a superuser may give a schema to a role only as a member of that role
GRANT aquagrow_warehouse TO CURRENT_USER;
CREATE SCHEMA warehouse AUTHORIZATION aquagrow_warehouse;
-- The changelog's CREATE SCHEMA IF NOT EXISTS is refused without the right to create schemas, even when it exists
GRANT CREATE ON DATABASE :"DBNAME" TO aquagrow_warehouse;

-- USAGE as well as CREATE: without it the user can create its two tables there but not read them, or the api's
GRANT USAGE, CREATE ON SCHEMA public TO aquagrow_warehouse;

GRANT SELECT ON public.suppliers, public.supplier_feed_types, public.feed_orders, public.feed_stock
    TO aquagrow_warehouse;

COMMIT;
