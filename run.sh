#!/usr/bin/env bash
# ./run.sh <data-folder> [--serve 8080]     |     ./run.sh test
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
# Java on Windows needs C:/... paths, not Git Bash /c/... paths
case "$(uname -s)" in MINGW*|MSYS*) here="$(cygpath -m "$here")";; esac
lib="$here/lib"; mkdir -p "$lib" "$here/build"
base=https://repo1.maven.org/maven2
for a in org/xerial/sqlite-jdbc/3.46.1.3/sqlite-jdbc-3.46.1.3.jar org/slf4j/slf4j-api/2.0.16/slf4j-api-2.0.16.jar; do
  f="$lib/${a##*/}"; [ -f "$f" ] || [ -n "${CP:-}" ] || curl -fsSL "$base/$a" -o "$f"
done
sep=:; case "$(uname -s)" in MINGW*|MSYS*) sep=';';; esac
cp="${CP:-$lib/sqlite-jdbc-3.46.1.3.jar$sep$lib/slf4j-api-2.0.16.jar}"
javac -d "$here/build" -cp "$cp" "$here"/src/*.java "$here"/test/*.java
if [ "${1:-}" = test ]; then exec java -cp "$here/build$sep$cp" SelfTest; fi
data="${1:?usage: run.sh <data-folder>}"; shift
exec java -Xmx2g -cp "$here/build$sep$cp" Main --data "$data" "$@"