#!/bin/sh
# Builds build/cink.apk. Run inside the devenv shell.
# "--unsigned" stops before signing and leaves build/unsigned.apk.
set -e
cd "$(dirname "$0")/.."
: "${ANDROID_JAR:?run inside devenv}" "${ANDROID_BUILD_TOOLS:?run inside devenv}"
T=$ANDROID_BUILD_TOOLS
B=build/app

rm -rf "$B" && mkdir -p "$B/gen" "$B/classes" "$B/dex"
"$T/aapt2" compile --dir app/res -o "$B/res.zip"
"$T/aapt2" link -I "$ANDROID_JAR" --manifest app/AndroidManifest.xml -A app/assets \
    --java "$B/gen" -o "$B/unsigned.apk" "$B/res.zip"
javac -encoding UTF-8 --release 8 -Xlint:-options -Xlint:-deprecation -nowarn -cp "$ANDROID_JAR" \
    -d "$B/classes" $(find core app/java "$B/gen" -name '*.java')
"$T/d8" --release --min-api 22 --lib "$ANDROID_JAR" --output "$B/dex" $(find "$B/classes" -name '*.class')
(cd "$B/dex" && jar uf ../unsigned.apk classes.dex)
"$T/zipalign" -f 4 "$B/unsigned.apk" "$B/aligned.apk"
if [ "$1" = --unsigned ]; then
    mv "$B/aligned.apk" build/unsigned.apk
    exit
fi

. tools/signing.sh
"$T/apksigner" sign --ks "$KEY" --ks-key-alias cink --ks-pass env:SIGNING_PASSWORD \
    --min-sdk-version 22 --out build/cink.apk "$B/aligned.apk"
ls -l build/cink.apk
