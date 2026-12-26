#!/bin/sh
# The same traffic every time, for 10 seconds. Only the data and the faults change.
#   sh tools/m04/traffic.sh <rows in m04_sales> [join|nplus1] [outside|inside] [ship requests per second]
ROWS=$1; NEWEST=${2:-join}; CALL=${3:-outside}; SHIP=${4:-25}
API=${API:-http://localhost:8080}/api/m04/sales
unset JAVA_TOOL_OPTIONS
java "$(dirname "$0")/Steady.java" 10 50 "$API/{n:$ROWS}" 20 "$API/by-customer/{n:$((ROWS / 10))}" \
  10 "$API/newest?mode=$NEWEST" "$SHIP" "POST:$API/{n:$ROWS}/ship?call=$CALL" | sort
