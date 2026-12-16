#!/bin/sh
# Core tests on the desktop. "cink-test live" also sends test sales to the EET Playground.
set -e
cd "$(dirname "$0")/.."
rm -rf build/test && mkdir -p build/test
javac -encoding UTF-8 --release 17 -Xlint:-options -d build/test $(find core test -name '*.java')
exec java -cp build/test cz.cink.eet.Tests "$@"
