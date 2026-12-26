-- Tables for module 6. Load with:  docker exec -i lab-db psql -U lab < db/m06.sql
DROP TABLE IF EXISTS m06_emails, m06_jobs, m06_orders, m06_payments, m06_payments_once;
CREATE TABLE m06_orders (id bigserial PRIMARY KEY, placed_at timestamptz NOT NULL DEFAULT clock_timestamp());
-- The queue: one row for each piece of work that still has to be done.
CREATE TABLE m06_jobs (
  id         bigserial PRIMARY KEY,
  kind       text NOT NULL,
  order_id   bigint NOT NULL,
  created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  taken_at   timestamptz,
  done_at    timestamptz,
  tries      int NOT NULL DEFAULT 0
);
CREATE INDEX m06_jobs_waiting ON m06_jobs (id) WHERE done_at IS NULL;
-- What the mail service really sent.
CREATE TABLE m06_emails (order_id bigint NOT NULL, sent_at timestamptz NOT NULL DEFAULT clock_timestamp());
-- What the payment service really charged. The second table refuses a repeated key.
CREATE TABLE m06_payments      (id bigserial PRIMARY KEY, order_id bigint NOT NULL, amount int NOT NULL, key text);
CREATE TABLE m06_payments_once (id bigserial PRIMARY KEY, order_id bigint NOT NULL, amount int NOT NULL, key text NOT NULL UNIQUE);
