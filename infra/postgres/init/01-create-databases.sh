#!/bin/sh
set -eu

psql --set ON_ERROR_STOP=1 \
    --set metadata_password="$METADATA_DATABASE_PASSWORD" \
    --set audit_password="$AUDIT_DATABASE_PASSWORD" \
    --username "$POSTGRES_USER" \
    --dbname postgres <<'SQL'
CREATE ROLE huaweidb_metadata
    LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT
    PASSWORD :'metadata_password';
CREATE ROLE huaweidb_audit
    LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT
    PASSWORD :'audit_password';
CREATE DATABASE huaweidb_metadata OWNER huaweidb_metadata;
CREATE DATABASE huaweidb_audit OWNER huaweidb_audit;
REVOKE CONNECT ON DATABASE postgres FROM PUBLIC;
SQL

psql --set ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname huaweidb_metadata <<'SQL'
CREATE EXTENSION IF NOT EXISTS vector;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
SQL

psql --set ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname huaweidb_audit <<'SQL'
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
SQL
