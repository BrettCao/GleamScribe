#!/bin/sh
set -eu

# Keep this file and server.env in LF format. Explicitly export sourced values.
set -a
. /www/server/shiguang-backend/server.env
set +a
exec /www/server/shiguang-backend/shiguang-server-http
