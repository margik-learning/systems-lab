#!/bin/sh
# Fills the three shards. Customer c lives on shard c % 3. 300 customers with 2,000 orders each.
for s in 0 1 2; do
docker exec -i lab-shard$s psql -q -U lab lab <<SQL
DROP TABLE IF EXISTS m07_orders;
CREATE TABLE m07_orders (customer_id bigint, product_id bigint, amount numeric(10,2));
INSERT INTO m07_orders SELECT c, 1 + (c * 7 + n * 131) % 1000, 5 + n % 95
FROM generate_series(1, 300) c, generate_series(1, 2000) n WHERE c % 3 = $s;
CREATE INDEX ON m07_orders (customer_id); CREATE INDEX ON m07_orders (product_id);
VACUUM ANALYZE m07_orders;
SQL
done
