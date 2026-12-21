#!/bin/sh
set -eu
psql -v ON_ERROR_STOP=1 --username postgres --dbname fincore <<'SQL'
\getenv pass APP_PASSWORD
CREATE ROLE fincore LOGIN PASSWORD :'pass';
ALTER DATABASE fincore OWNER TO fincore;
ALTER SCHEMA public OWNER TO fincore;
SQL
