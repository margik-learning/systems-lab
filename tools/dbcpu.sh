#!/bin/sh
# CPU time used by the database container since it started, in milliseconds.
docker exec lab-db sh -c 'if [ -f /sys/fs/cgroup/cpu.stat ] && grep -q usage_usec /sys/fs/cgroup/cpu.stat; then
  awk "/usage_usec/ {printf \"%d\n\", \$2/1000}" /sys/fs/cgroup/cpu.stat
else awk "{printf \"%d\n\", \$1/1000000}" /sys/fs/cgroup/cpuacct/cpuacct.usage; fi'
