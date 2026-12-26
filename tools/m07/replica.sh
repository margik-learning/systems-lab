#!/bin/sh
# Lets a second database copy the first one over the Docker network, then starts it on port 5434.
docker exec lab-db sh -c 'grep -q "replication lab" "$PGDATA/pg_hba.conf" || echo "host replication lab all scram-sha-256" >> "$PGDATA/pg_hba.conf"'
docker exec lab-db psql -q -U lab lab -c "SELECT pg_reload_conf()" >/dev/null
docker compose -f docker-compose.yml -f tools/m07/compose.yml --profile replica up -d replica
