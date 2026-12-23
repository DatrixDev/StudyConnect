#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
build="${STUDYCONNECT_DEMO_BUILD:-server/target}"
if [[ "${1:-stats}" == 'seed' ]]; then
  mvn -B -ntp -pl server -am -Pdeploy-dist package
fi
if [[ ! -f "$build/server-1.0-SNAPSHOT.jar" ]]; then
  echo 'Chay mvn -pl server -am -Pdeploy-dist package truoc.' >&2
  exit 1
fi
exec java -cp "$build/server-1.0-SNAPSHOT.jar:$build/lib/*" com.studyconnect.server.demo.DemoCli "$@"
