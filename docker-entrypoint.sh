#!/bin/sh
set -eu

# Fly.io mounts volumes as root with 0755 permissions. Make the storage
# directory writable before dropping privileges to the application user.
if [ -d /app/data ]; then
  chown -R appuser:appuser /app/data || true
fi

if command -v setpriv >/dev/null 2>&1; then
  exec setpriv --reuid=10001 --regid=10001 --clear-groups -- java -jar /app/app.jar
fi

exec java -jar /app/app.jar
