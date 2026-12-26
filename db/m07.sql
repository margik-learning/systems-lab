-- Module 7: extra tables. Run once:  docker exec -i lab-db psql -U lab lab < db/m07.sql
CREATE TABLE IF NOT EXISTS m07_prices (product_id bigint PRIMARY KEY, price numeric(10,2) NOT NULL);
INSERT INTO m07_prices SELECT id, 10 + id % 90 FROM products ON CONFLICT DO NOTHING;
CREATE TABLE IF NOT EXISTS m07_status (order_id bigint PRIMARY KEY, status text NOT NULL);
INSERT INTO m07_status SELECT id, status FROM orders ON CONFLICT DO NOTHING;
CREATE TABLE IF NOT EXISTS m07_product_sales (product_id bigint PRIMARY KEY, sold bigint NOT NULL);
CREATE TABLE IF NOT EXISTS m07_sales (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, product_id bigint NOT NULL, at timestamptz DEFAULT now());
CREATE TABLE IF NOT EXISTS m07_events (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, payload text NOT NULL);
CREATE TABLE IF NOT EXISTS m07_stock (id bigint PRIMARY KEY, quantity bigint NOT NULL, version bigint NOT NULL);
INSERT INTO m07_stock SELECT g, 1000000000, 0 FROM generate_series(1, 1000) g ON CONFLICT DO NOTHING;
VACUUM ANALYZE;
