-- Test data for the lab. Everything here is generated, and the same every time.
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;
CREATE TABLE customers (id bigint PRIMARY KEY, name text NOT NULL);
CREATE TABLE products  (id bigint PRIMARY KEY, name text NOT NULL);
CREATE TABLE orders (
  id          bigint PRIMARY KEY,
  customer_id bigint NOT NULL REFERENCES customers,
  status      text NOT NULL,
  placed_at   timestamp NOT NULL
);
CREATE TABLE order_items (
  id         bigint PRIMARY KEY,
  order_id   bigint NOT NULL REFERENCES orders,
  product_id bigint NOT NULL REFERENCES products,
  quantity   int NOT NULL,
  price      numeric(10,2) NOT NULL
);
INSERT INTO customers SELECT g, 'Customer ' || g FROM generate_series(1, 20000) g;
INSERT INTO products  SELECT g, 'Product ' || g  FROM generate_series(1, 1000) g;
-- 200,000 orders. Customer 1 has 10, customer 2 has 100, customer 3 has 1,000. The rest share what is left.
INSERT INTO orders
SELECT g,
       CASE WHEN g <= 10 THEN 1 WHEN g <= 110 THEN 2 WHEN g <= 1110 THEN 3 ELSE 4 + g % 19997 END,
       (ARRAY['PLACED','PACKED','SHIPPED','DELIVERED'])[1 + g % 4],
       timestamp '2026-01-01' + g * interval '2 minutes'
FROM generate_series(1, 200000) g;
-- Four items in every order: 800,000 rows.
INSERT INTO order_items
SELECT (o - 1) * 4 + n, o, 1 + (o * 7 + n * 131) % 1000, 1 + (o + n) % 3, 5 + ((o * n) % 9500) / 100.0
FROM generate_series(1, 200000) o, generate_series(1, 4) n;
CREATE INDEX orders_customer  ON orders (customer_id);
CREATE INDEX items_order      ON order_items (order_id);
VACUUM ANALYZE;
