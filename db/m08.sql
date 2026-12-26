-- Module 8: a table of messages to send. Nobody ever deletes the ones that were sent.
-- Load it with: docker exec -i lab-db psql -U lab lab < db/m08.sql
DROP TABLE IF EXISTS m08_outbox;
CREATE TABLE m08_outbox (
  id      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id bigint NOT NULL,
  body    text NOT NULL,
  sent_at timestamp
);
