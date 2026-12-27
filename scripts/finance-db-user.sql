-- Creates finance's database user and the rights it needs, in the api's database. Run it once, before
-- finance first starts, as the api's database user: the owner of the database and of the api's tables, with
-- CREATEROLE (a superuser works too):
--
--   psql "$DATABASE_URL" -v finance_password=<from the secret> -f scripts/finance-db-user.sql
--
-- The finance user then
--   * owns the schema finance, where its changelog creates every table;
--   * may create tables in public, for its two Liquibase bookkeeping tables (finance_databasechangelog and
--     finance_databasechangeloglock), and nothing more there;
--   * may read, never change, the four api tables that scripts/finance-copy.sql copies from, so the copy runs as
--     the finance user. Revoke that afterwards with:
--       REVOKE SELECT ON public.expenditures, public.employees, public.salary_payments, public.batches
--           FROM aquagrow_finance;

\set ON_ERROR_STOP on

\if :{?finance_password}
\else
    \set finance_password ''
\endif
-- An unset shell variable arrives here as an empty password, with which nobody can sign in
SELECT :'finance_password' <> '' AS has_password \gset
\if :has_password
\else
    \echo 'Usage: psql <database> -v finance_password=<password> -f scripts/finance-db-user.sql'
    DO $$ BEGIN RAISE EXCEPTION 'The finance user''s password is missing: pass -v finance_password=<password>'; END $$;
\endif

BEGIN;

CREATE ROLE aquagrow_finance LOGIN PASSWORD :'finance_password';

-- PostgreSQL 15: a user who is not a superuser may give a schema to a role only as a member of that role
GRANT aquagrow_finance TO CURRENT_USER;
CREATE SCHEMA finance AUTHORIZATION aquagrow_finance;
-- The changelog's CREATE SCHEMA IF NOT EXISTS is refused without the right to create schemas, even when it exists
GRANT CREATE ON DATABASE :"DBNAME" TO aquagrow_finance;

-- USAGE as well as CREATE: without it the user can create its two tables there but not read them, or the api's
GRANT USAGE, CREATE ON SCHEMA public TO aquagrow_finance;

GRANT SELECT ON public.expenditures, public.employees, public.salary_payments, public.batches
    TO aquagrow_finance;

COMMIT;
