#!/bin/sh
set -eu

mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" <<SQL
CREATE USER IF NOT EXISTS 'huaweidb_query_ro'@'%' IDENTIFIED BY '${QUERY_DATASOURCE_PASSWORD}';
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'huaweidb_query_ro'@'%';
GRANT SELECT ON dbgpt_retail_analytics.* TO 'huaweidb_query_ro'@'%';
ALTER USER 'huaweidb_query_ro'@'%' WITH MAX_USER_CONNECTIONS 8;
FLUSH PRIVILEGES;
SQL
