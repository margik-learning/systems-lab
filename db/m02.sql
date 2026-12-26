-- Module 2. Load it once:  docker exec -i lab-db psql -U lab lab < db/m02.sql
CREATE TABLE IF NOT EXISTS m02_events (
  id       bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL,
  note     text NOT NULL,
  saved_at timestamptz NOT NULL DEFAULT now()
);
TRUNCATE m02_events;
