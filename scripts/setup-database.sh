#!/usr/bin/env sh
# Creates the sudoku_online database and the "sudoku" MySQL account (macOS / Linux).
#
# Usage (from the project folder):
#   export SUDOKU_DB_PASSWORD='choose-a-password'
#   sh scripts/setup-database.sh            # prompts for the MySQL root password
set -eu

: "${SUDOKU_DB_PASSWORD:?Set SUDOKU_DB_PASSWORD first, e.g. export SUDOKU_DB_PASSWORD=choose-a-password}"
case "$SUDOKU_DB_PASSWORD" in
  *\'* | *\\* | *'|'*) echo "Please choose a password without quotes, backslashes or '|'." >&2; exit 1 ;;
esac

MYSQL="${MYSQL:-mysql}"
DIR="$(cd "$(dirname "$0")" && pwd)"
sed "s|__SUDOKU_DB_PASSWORD__|$SUDOKU_DB_PASSWORD|g" "$DIR/../database/create-database.sql" \
  | "$MYSQL" --host="${MYSQL_HOST:-127.0.0.1}" --port="${MYSQL_PORT:-3306}" --user="${MYSQL_ROOT_USER:-root}" -p
echo "Done. Start the server with SUDOKU_DB_PASSWORD set to the same password."
