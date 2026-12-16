#!/bin/sh
# Builds, installs over adb keeping the data, and starts the app.
set -e
cd "$(dirname "$0")/.."
tools/build.sh
adb install -r build/cink.apk
adb shell am start -n cz.cink.app/.MainActivity
