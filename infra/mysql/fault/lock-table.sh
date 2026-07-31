#!/bin/sh
set -eu

duration_seconds="${1:-5}"
case "$duration_seconds" in
    *[!0-9]*|'') exit 2 ;;
esac

MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql --user=root dbgpt_retail_analytics \
    --execute="LOCK TABLES sales_orders WRITE; SELECT SLEEP(${duration_seconds}); UNLOCK TABLES;"
