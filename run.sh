#!/bin/sh
# Starts the account server and the app together. Press Ctrl+C to stop both.
set -e
cd "$(dirname "$0")"
command -v mvn >/dev/null || { echo "Maven is missing. Install it with: sdk install maven"; exit 1; }
if [ -f .env ]; then set -a; . ./.env; set +a; fi
if [ ! -f desktop/target/app/jobhunt.jar ] || [ ! -f server/target/app/jobhunt-server.jar ] || [ -n "$(find server/src desktop/src server/pom.xml desktop/pom.xml -newer desktop/target/app/jobhunt.jar -print | head -1)" ]; then
  echo "Building..."; mvn -q clean package
fi
java -jar server/target/app/jobhunt-server.jar &
SERVER=$!
trap 'kill $SERVER 2>/dev/null' EXIT INT TERM
sleep 2
kill -0 $SERVER 2>/dev/null || { echo "The account server did not start. See the message above."; exit 1; }
echo "Opening jobHunt at http://127.0.0.1:47821"
# The app itself never needs these, so it does not get them.
unset CLAUDE_API_KEY SMTP_PASSWORD GOOGLE_CLIENT_SECRET
JOBHUNT_SERVER="http://127.0.0.1:${PORT:-8080}" java -jar desktop/target/app/jobhunt.jar
