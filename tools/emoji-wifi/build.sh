#!/bin/sh
# Builds and installs the helper. Run inside devenv.
set -e
cd "$(dirname "$0")/../.."
T=$ANDROID_BUILD_TOOLS
B=build/emoji-wifi
rm -rf "$B" && mkdir -p "$B/classes"
"$T/aapt2" link -I "$ANDROID_JAR" --manifest tools/emoji-wifi/AndroidManifest.xml -o "$B/a.apk"
javac -encoding UTF-8 --release 8 -Xlint:-options -nowarn -cp "$ANDROID_JAR" -d "$B/classes" tools/emoji-wifi/MainActivity.java
"$T/d8" --release --min-api 22 --lib "$ANDROID_JAR" --output "$B" $(find "$B/classes" -name '*.class')
(cd "$B" && jar uf a.apk classes.dex)
"$T/zipalign" -f 4 "$B/a.apk" "$B/b.apk"
. tools/signing.sh
"$T/apksigner" sign --ks "$KEY" --ks-pass env:SIGNING_PASSWORD --min-sdk-version 22 --out build/emoji-wifi.apk "$B/b.apk"
adb install -r build/emoji-wifi.apk
