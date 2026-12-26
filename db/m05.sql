-- Module 5, project 2: a small shop whose data grows month by month. Run it once:
--   docker exec -i lab-db psql -U lab -d lab < db/m05.sql
-- Running it again puts everything back to month 0.
DROP TABLE IF EXISTS m05_order_items, m05_orders, m05_day_totals;
CREATE TABLE m05_orders (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  customer_id bigint NOT NULL,
  status      text NOT NULL,
  placed_at   timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE m05_order_items (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id   bigint NOT NULL REFERENCES m05_orders,
  product_id bigint NOT NULL,
  quantity   int NOT NULL,
  price      numeric(10,2) NOT NULL
);
CREATE INDEX m05_orders_customer ON m05_orders (customer_id, id DESC);
CREATE INDEX m05_items_order     ON m05_order_items (order_id);
CREATE TABLE m05_day_totals (day date PRIMARY KEY, orders bigint NOT NULL, revenue numeric(14,2) NOT NULL);
INSERT INTO m05_day_totals VALUES (date '2026-01-01', 0, 0);
