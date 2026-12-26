#!/bin/bash
# One line of the module 7 experiment: load on the order history, and how busy each part was.
#   bash tools/m07/bottleneck.sh "<label>" <ports of the copies to use> <none|redis|local> <users> [seconds]
# Busy means CPU used as a percentage of that container's own CPU limit.
used(){ docker exec $1 sh -c 'if grep -q usage_usec /sys/fs/cgroup/cpu.stat 2>/dev/null; then awk "/usage_usec/{print int(\$2/1000)}" /sys/fs/cgroup/cpu.stat; else awk "{print int(\$1/1000000)}" /sys/fs/cgroup/cpuacct/cpuacct.usage; fi'; }
limit(){ docker inspect -f '{{.HostConfig.NanoCpus}}' $1; }
now(){ perl -MTime::HiRes=time -e 'printf "%d", time * 1e9'; }
parts="lab-copy1 lab-copy2 lab-copy3 lab-db lab-redis"
secs=${5:-6}; i=0
PORTS=$2 java tools/m07/Post.java GET "http://localhost:{port}/api/m07/history/{k}?cache=$3&ttl=300" $4 $secs 1 5000 >/tmp/m07-load.txt &
sleep 2.5   # let the load generator start, so that only busy seconds are counted
for p in $parts; do a[$i]=$(used $p); t[$i]=$(now); i=$((i+1)); done
sleep $((secs - 2)); i=0; line="   busy:"
for p in $parts; do u=$(used $p); n=$(now); l=$(limit $p); [ "$l" = 0 ] && l=$(( $(getconf _NPROCESSORS_ONLN) * 1000000000 ))
  line="$line ${p#lab-} $(awk -v u=$((u-a[i])) -v d=$((n-t[i])) -v l=$l 'BEGIN{printf "%d%%", u*1e6*1e9*100/(d*l)}')"; i=$((i+1)); done
wait; echo "$1: $(head -1 /tmp/m07-load.txt)"; echo "$line"
