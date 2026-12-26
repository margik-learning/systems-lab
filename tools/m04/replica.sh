#!/bin/sh
# Starts a second database that copies everything from the first, on port 5434.
#   sh tools/m04/replica.sh          start it (copies about 2 GB first)
#   docker rm -f lab-replica         remove it
set -e
docker exec lab-db sh -c 'grep -q "replication all all" "$PGDATA/pg_hba.conf" || echo "host replication all all scram-sha-256" >> "$PGDATA/pg_hba.conf"'
docker exec lab-db psql -U lab -qc "SELECT pg_reload_conf()" >/dev/null
NET=$(docker inspect lab-db --format '{{range $k, $v := .NetworkSettings.Networks}}{{$k}}{{end}}')
docker run -d --name lab-replica --network "$NET" -p 5434:5432 -e PGPASSWORD=lab --user postgres --entrypoint sh postgres:18 -c '
  mkdir -p /tmp/data && chmod 700 /tmp/data &&
  pg_basebackup -h lab-db -U lab -D /tmp/data -R -X stream -c fast &&
  exec postgres -D /tmp/data -c shared_preload_libraries=pg_stat_statements -c hot_standby_feedback=off'
