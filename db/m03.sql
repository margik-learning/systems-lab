-- Module 3, "More threads, less work done": one row that everybody wants to change.
CREATE TABLE IF NOT EXISTS m03_stock (product_id bigint PRIMARY KEY, left_over bigint NOT NULL);
INSERT INTO m03_stock SELECT g, 1000000000 FROM generate_series(1, 1000) g ON CONFLICT DO NOTHING;
