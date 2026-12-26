-- Good plans that turn bad on their own. Uses two tables of its own (about 400 MB).
--   docker exec -i lab-db psql -U lab < tools/m04/plans.sql
-- Needs the index from "Finding one row in ten million": m04_tracking (order_id).
\set QUIET on
\pset footer off
DROP TABLE IF EXISTS m04_jobs, m04_batches;
CREATE TABLE m04_jobs (id bigint PRIMARY KEY, day date NOT NULL, order_id bigint NOT NULL, state text NOT NULL, note text NOT NULL)
  WITH (autovacuum_enabled = false);
INSERT INTO m04_jobs SELECT g, date '2026-01-01' + g / 30000, 1 + (g::bigint * 7919) % 200000, 'DONE', md5(g::text)
FROM generate_series(1, 2999999) g;
INSERT INTO m04_jobs SELECT g, date '2026-04-11', 1 + (g::bigint * 7919) % 200000, 'WAITING', md5(g::text)
FROM generate_series(3000000, 3000199) g;
CREATE INDEX m04_jobs_state ON m04_jobs (state);
VACUUM ANALYZE m04_jobs;

\echo ==== 1a. The 20 oldest waiting jobs, with 200 waiting
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM m04_jobs WHERE state = 'WAITING' ORDER BY id LIMIT 20;
INSERT INTO m04_jobs SELECT g, date '2026-04-11', 1 + (g::bigint * 7919) % 200000, 'WAITING', md5(g::text)
FROM generate_series(3000200, 3029999) g;
\echo ==== 1b. A busy evening: 30,000 waiting. The statistics are still the old ones
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM m04_jobs WHERE state = 'WAITING' ORDER BY id LIMIT 20;
VACUUM ANALYZE m04_jobs;
\echo ==== 1c. At night the statistics are refreshed. Same query
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM m04_jobs WHERE state = 'WAITING' ORDER BY id LIMIT 20;
CREATE INDEX m04_jobs_state_id ON m04_jobs (state, id);
\echo ==== 1d. With an index on (state, id)
EXPLAIN (ANALYZE, BUFFERS) SELECT * FROM m04_jobs WHERE state = 'WAITING' ORDER BY id LIMIT 20;

-- A second table: 100 days with 10,000 rows each, and then a day the statistics have never seen.
CREATE TABLE m04_batches (id bigint PRIMARY KEY, order_id bigint NOT NULL, day date NOT NULL) WITH (autovacuum_enabled = false);
INSERT INTO m04_batches SELECT g, 1 + (g::bigint * 7919) % 200000, date '2026-01-01' + g / 10000 FROM generate_series(0, 999999) g;
CREATE INDEX m04_batches_day ON m04_batches (day);
ANALYZE m04_batches;
INSERT INTO m04_batches SELECT g, 1 + (g::bigint * 7919) % 200000, date '2026-04-11' FROM generate_series(1000000, 1039999) g;
\echo ==== 2a. All tracking events for the 40,000 rows of today. The statistics have never seen today
EXPLAIN (ANALYZE, BUFFERS) SELECT count(*), max(t.happened_at) FROM m04_batches b JOIN m04_tracking t ON t.order_id = b.order_id WHERE b.day = date '2026-04-11';
ANALYZE m04_batches;
\echo ==== 2b. After ANALYZE
EXPLAIN (ANALYZE, BUFFERS) SELECT count(*), max(t.happened_at) FROM m04_batches b JOIN m04_tracking t ON t.order_id = b.order_id WHERE b.day = date '2026-04-11';

\echo ==== 3. A prepared query: the first five runs are planned for their value, later runs may share one plan
PREPARE jobs(text) AS SELECT count(*), min(day) FROM m04_jobs WHERE state = $1;
EXPLAIN EXECUTE jobs('WAITING');
EXECUTE jobs('DONE'); EXECUTE jobs('DONE'); EXECUTE jobs('DONE'); EXECUTE jobs('DONE');
EXPLAIN EXECUTE jobs('WAITING');
SELECT generic_plans, custom_plans FROM pg_prepared_statements WHERE name = 'jobs';
