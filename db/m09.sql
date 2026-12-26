-- Module 9. Load it once: docker exec -i lab-db psql -U lab -d lab < db/m09.sql
DROP TABLE IF EXISTS m09_shipments, m09_stock, m09_page_views;
-- One shipment per order. Every city belongs to one country and one warehouse, so the three columns say the same thing.
CREATE TABLE m09_shipments (
  order_id  bigint PRIMARY KEY REFERENCES orders,
  country   text NOT NULL,
  city      text NOT NULL,
  warehouse text NOT NULL,
  carrier   text NOT NULL
);
INSERT INTO m09_shipments
SELECT id, 'country-' || id % 10, 'city-' || id % 10, 'warehouse-' || id % 10,
       -- One carrier started recently: all its 5,000 shipments are among the newest orders.
       CASE WHEN id > 195000 THEN 'carrier-new' ELSE 'carrier-' || (id / 10) % 4 END FROM orders;
CREATE INDEX m09_shipments_city ON m09_shipments (city);
CREATE TABLE m09_stock (product_id bigint PRIMARY KEY REFERENCES products, quantity int NOT NULL);
INSERT INTO m09_stock SELECT id, 1000 FROM products;
CREATE TABLE m09_page_views (page text PRIMARY KEY, views bigint NOT NULL);
INSERT INTO m09_page_views VALUES ('order', 0);
VACUUM ANALYZE m09_shipments, m09_stock, m09_page_views;
