-- Module 10. Load it with:  docker exec -i lab-db psql -q -U lab < db/m10.sql
DROP TABLE IF EXISTS m10_messages, m10_tickets, m10_visits;
-- The support desk of Project 4: 400,000 tickets, 1,200,000 messages. Customers 1 to 2,000 have 200 tickets each.
CREATE TABLE m10_tickets (
  id bigint PRIMARY KEY, customer_id bigint NOT NULL, order_id bigint NOT NULL,
  subject text NOT NULL, status text NOT NULL, at timestamp NOT NULL);
CREATE TABLE m10_messages (
  id bigint PRIMARY KEY, ticket_id bigint NOT NULL, author text NOT NULL, body text NOT NULL, at timestamp NOT NULL);
INSERT INTO m10_tickets SELECT g, 1 + g % 2000, 1 + g % 200000, 'Question about order ' || (1 + g % 200000),
  (ARRAY['OPEN','WAITING','CLOSED','CLOSED'])[1 + g % 4], timestamp '2026-01-01' + g * interval '1 minute'
FROM generate_series(1, 400000) g;
INSERT INTO m10_messages SELECT (t - 1) * 3 + n, t, CASE WHEN n = 2 THEN 'agent' ELSE 'customer' END,
  repeat('Where is my parcel? ', 6), timestamp '2026-01-01' + (t * 1 + n * 10) * interval '1 minute'
FROM generate_series(1, 400000) t, generate_series(1, 3) n;
CREATE INDEX m10_messages_ticket ON m10_messages (ticket_id);
-- For "What only shows after 24 hours": a table that starts empty and grows.
CREATE TABLE m10_visits (id bigint GENERATED ALWAYS AS IDENTITY, customer_id bigint NOT NULL, at timestamp NOT NULL DEFAULT now());
VACUUM ANALYZE m10_tickets, m10_messages, m10_visits;
