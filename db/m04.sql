-- Module 4 data. Run once, after the database is up (about a minute, about 1 GB of disk):
--   docker exec -i lab-db psql -U lab < db/m04.sql
-- To remove it again: DROP TABLE m04_tracking, m04_imports, m04_stock, m04_sales;  DROP FUNCTION m04_grow;
\timing on
DROP TABLE IF EXISTS m04_tracking, m04_imports, m04_stock, m04_sales;

-- Ten million tracking events: 50 for each of the 200,000 orders. The index on order_id is missing on purpose.
CREATE TABLE m04_tracking (
  id          bigint NOT NULL,
  order_id    bigint NOT NULL,
  place       text NOT NULL,
  happened_at timestamp NOT NULL,
  note        text NOT NULL
);
INSERT INTO m04_tracking
SELECT g, 1 + (g::bigint * 7919) % 200000, 'Depot ' || g % 300, timestamp '2026-01-01' + g * interval '3 seconds', md5(g::text)
FROM generate_series(1, 10000000) g;
ALTER TABLE m04_tracking ADD PRIMARY KEY (id);

-- An empty table to import into.
CREATE TABLE m04_imports (
  id         bigint PRIMARY KEY,
  order_id   bigint NOT NULL,
  product_id bigint NOT NULL,
  place      text NOT NULL,
  note       text NOT NULL
);

-- Stock levels: few rows, updated all the time. Automatic clean-up is off here, so that you decide when it happens.
CREATE TABLE m04_stock (
  product_id bigint PRIMARY KEY,
  quantity   int NOT NULL,
  shelf      text NOT NULL
) WITH (autovacuum_enabled = false);
INSERT INTO m04_stock SELECT g, 100, 'Shelf ' || md5(g::text) FROM generate_series(1, 10000) g;

-- The module experiment: one table that you grow. Each customer has 10 sales, however large the table is.
CREATE TABLE m04_sales (
  id          bigint PRIMARY KEY,
  customer_id bigint NOT NULL,
  status      text NOT NULL,
  placed_at   timestamp NOT NULL,
  note        text NOT NULL
);
CREATE INDEX m04_sales_customer ON m04_sales (customer_id);
-- Adds rows until the table has `target` of them (use 10000, 100000, 1000000, ...).
CREATE OR REPLACE FUNCTION m04_grow(target bigint) RETURNS bigint LANGUAGE sql AS $$
  WITH have AS (SELECT count(*) AS n FROM m04_sales)
  INSERT INTO m04_sales
  SELECT n + g, n / 10 + 1 + ((g * 7919) % (target - n)) / 10,
         (ARRAY['PLACED','PACKED','SHIPPED','DELIVERED'])[1 + g % 4],
         timestamp '2026-01-01' + (n + g) * interval '10 seconds', md5((n + g)::text)
  FROM have, generate_series(1, target - n) g;
  SELECT count(*) FROM m04_sales;
$$;
SELECT m04_grow(10000);
VACUUM ANALYZE m04_tracking, m04_stock, m04_sales;
