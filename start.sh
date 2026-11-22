#!/usr/bin/env sh
# Starts Sudoku Online (macOS / Linux):  sh start.sh      (or: sh start.sh demo)
# Then open http://localhost:8080 . Press Ctrl+C to stop.
# Needs Java 21 and the MySQL database from DEPLOYMENT.md (step 2).
# No MySQL? "sh start.sh demo" uses a built-in database instead.
cd "$(dirname "$0")" || exit 1

if [ "$1" = "demo" ]; then
  echo "Starting Sudoku Online in demo mode (built-in database)..."
  exec sh ./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
fi

if [ -z "$SUDOKU_DB_PASSWORD" ]; then
  printf "Database password (the one you chose during setup): "
  stty -echo 2>/dev/null; read -r SUDOKU_DB_PASSWORD; stty echo 2>/dev/null; echo
  export SUDOKU_DB_PASSWORD
fi
echo "Starting Sudoku Online..."
exec sh ./mvnw spring-boot:run
