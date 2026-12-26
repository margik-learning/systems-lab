#!/bin/sh
# What one request costs: CPU in the app and in the database, from a short run.
#   tools/m01/cost.sh '<url>' <users> <seconds>
app() { curl -s localhost:${PORT:-8080}/api/lab/usage | sed 's/.*"processCpuMs":\([0-9]*\).*/\1/'; }
here=$(dirname "$0")
a0=$(app); d0=$("$here"/../dbcpu.sh)
line=$(java "$here"/../Load.java "$1" "$2" "$3" 0)
a1=$(app); d1=$("$here"/../dbcpu.sh)
echo "$line"
echo "$line" | awk -v s="$3" -v a=$((a1 - a0)) -v d=$((d1 - d0)) '{split($2, r, "="); n = r[2] * s;
  printf "  %d requests: app CPU %.2f ms each, database CPU %.2f ms each, both together keep %.1f cores busy\n", n, a / n, d / n, (a + d) / s / 1000}'
