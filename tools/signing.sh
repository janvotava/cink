# Sourced by the build scripts. Takes SIGNING_KEY (a base64 keystore) and SIGNING_PASSWORD from the
# environment or .env, creates them on the first build, and puts the key in the temporary file $KEY.
#
# Updates must be signed with the same key, otherwise Android demands an uninstall, which deletes
# the stored sales.
if [ -z "$SIGNING_KEY" ] && [ -f .env ]; then . ./.env; fi
SIGNING_TMP=$(mktemp -d)
trap 'rm -rf "$SIGNING_TMP"' EXIT
KEY=$SIGNING_TMP/cink.jks
if [ -z "$SIGNING_KEY" ]; then
    if [ -f .env ]; then echo "SIGNING_KEY is missing in .env" >&2; exit 1; fi
    SIGNING_PASSWORD=$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')
    export SIGNING_PASSWORD
    keytool -genkeypair -keystore "$KEY" -alias cink -storepass:env SIGNING_PASSWORD -storetype PKCS12 \
        -keyalg RSA -keysize 2048 -validity 20000 -dname CN=Cink
    (umask 077 && printf 'SIGNING_PASSWORD=%s\nSIGNING_KEY=%s\n' "$SIGNING_PASSWORD" \
        "$(base64 < "$KEY" | tr -d '\n')" > .env)
else
    printf %s "$SIGNING_KEY" | base64 -d > "$KEY"
fi
: "${SIGNING_PASSWORD:?is missing in .env}"
export SIGNING_PASSWORD
