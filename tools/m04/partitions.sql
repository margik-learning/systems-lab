-- The tracking events again, cut into one piece per month (about 1.4 GB, a minute).
--   docker exec -i lab-db psql -U lab < tools/m04/partitions.sql
\set QUIET on
\pset footer off
DROP TABLE IF EXISTS m04_tracking_parts;
CREATE TABLE m04_tracking_parts (LIKE m04_tracking) PARTITION BY RANGE (happened_at);
SELECT format('CREATE TABLE m04_tracking_%s PARTITION OF m04_tracking_parts FOR VALUES FROM (%L) TO (%L)',
              to_char(m, 'YYYY_MM'), m, m + interval '1 month')
FROM generate_series(timestamp '2026-01-01', timestamp '2026-12-01', interval '1 month') m \gexec
INSERT INTO m04_tracking_parts SELECT * FROM m04_tracking;
CREATE INDEX ON m04_tracking_parts (order_id);
VACUUM ANALYZE m04_tracking_parts;
SET jit = off;
\echo ==== A. A question about one week: only one piece is read
EXPLAIN (ANALYZE, BUFFERS) SELECT place, count(*) FROM m04_tracking_parts WHERE happened_at >= '2026-06-08' AND happened_at < '2026-06-15' GROUP BY place;
\echo ==== The same question to the table in one piece
EXPLAIN (ANALYZE, BUFFERS) SELECT place, count(*) FROM m04_tracking WHERE happened_at >= '2026-06-08' AND happened_at < '2026-06-15' GROUP BY place;
\echo ==== B. A question that does not name a date: every piece is opened
EXPLAIN (ANALYZE, BUFFERS) SELECT id, place FROM m04_tracking_parts WHERE order_id = 4242;
\echo ==== C. Removing January
\timing on
BEGIN; DELETE FROM m04_tracking WHERE happened_at < '2026-02-01'; ROLLBACK;
DROP TABLE m04_tracking_2026_01;
