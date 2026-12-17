# AGENTS.md

Cink is a simple Android till for Czech sales registration (EET 2.0, mandatory from 1 January 2027). It supports Android 5.1 (API 22) and the built-in printer of SUNMI terminals. The screen is 540x960.

## Conventions

- Code, comments and commit messages are in English. Everything the user sees is in Czech and lives in `app/res/values/strings.xml`.
- Versioning is Jujutsu (`jj commit -m ...`) on top of git.
- Commit messages describe the change and nothing else. Never add `Co-Authored-By`, "Generated with" or any other mention of Claude or AI to commits or pull requests.
- Plain Java with no Gradle, AndroidX or other dependencies. Keep it that way, and do not copy third-party code, so that nothing needs attribution.
- Nothing specific to one shop belongs in the code. Company, item text and logo are settings on the device.

## Commands

The tools come from devenv (`direnv allow`, or prefix with `devenv shell --`).

- `cink-build` builds `build/cink.apk` by calling aapt2, javac, d8 and apksigner directly (`tools/build.sh`).
- `cink-install` builds, installs over adb keeping the data, and starts the app.
- `cink-test` runs the tests of `core/` on the desktop JVM. `cink-test live` also sends sales to the tax office's test server (Playground).
- `tools/emoji-wifi/build.sh` builds and installs a separate helper app, see below.

There is no linter, and no way to run one test: `test/cz/cink/eet/Tests.java` is a single `main` with asserts. `app/` has no automated tests and is checked on the terminal.

To release, raise `versionCode` and `versionName` in `app/AndroidManifest.xml` and the version in the `about` string, then push a tag such as `v0.2`. GitHub Actions (`.github/workflows/build.yml`) builds the APK, and a second job signs it and attaches it to a release. That job uses the GitHub environment `release`, which has to exist with a required reviewer, a `v*` tag rule and the secrets `SIGNING_KEY` and `SIGNING_PASSWORD` with the values from `.env`.

`.env` holds the signing key (`SIGNING_KEY`, a base64 keystore) and its password (`SIGNING_PASSWORD`). It is git-ignored and created by the first build. Losing it means the app can only be updated by uninstalling it, which deletes the stored sales.

## Architecture

`core/` (`cz.cink.eet`) is the EET protocol. It must not use Android classes, because the tests run it on the desktop, nor anything missing in API 22, because the build compiles against android-34 and will not notice. `app/` (`cz.cink.app`) is the Android application.

### Life of a sale

1. `MainActivity.createSale` checks the clock and certificate. `Db.create` takes the next number and stores the sale in one transaction, including the finished `Data` element (`Message.data`).
2. `SendService`, a single-threaded queue, wraps that stored `Data` in a newly signed message for every attempt (`Message.sign`), posts it (`Client`) and stores the outcome (`Response`). `WakeReceiver` restarts it after boot or an update, on connectivity changes and at the alarm for the next retry.
3. Activities refresh on the `SendService.CHANGED` broadcast.

Rules that span these classes:

- `Data` never changes once stored. The tax office uses it to recognise a repeated submission. Only the header (UUID, time of sending, first-attempt flag) is new each time.
- `Client` makes one POST without redirects or hidden retries. Retrying belongs to the queue.
- The tax office signs its confirmations, but Cink does not check that signature. It trusts them because they come over HTTPS from the official server.
- `Response.parse` never throws, and anything unclear means retry, SOAP faults included. A confirmation counts only if its UUID and test flag match what was sent.
- `maybe_registered` is set before an attempt and cleared only if the message certainly was not registered. `Db.cancel` refuses such sales. They, and all registered ones, can only be corrected by a refund, which is a new sale with a negative amount. A sale that was certainly rejected cannot be refunded.
- `blocked` marks waiting sales that need the user (missing or refused certificate) and not just time, so the till can say so.
- The clock may be set back at any time. Alarms count from now, and a `next_attempt` too far ahead is ignored.
- Registered and cancelled sales are final. Cancelled ones stay in the database but count nowhere.
- Items (`Item`) are only for the receipt. EET gets just the total.
- Schema changes need a migration in `Db.onUpgrade`, the database holds real records. A damaged database is put aside as `cink.db.damaged-*`, never deleted.

### Signing

`Xml` is a tree that can only be written in exclusive canonical form, so any part of it can be hashed and signed as it is. The tests check the result with the JDK's own XML signature validation.

### Playground and production

Everything goes to the Playground, with the bundled public certificate (`app/assets/playground.p12`) and unit 303, until production is switched on in the settings. That requires an imported certificate, a unit number and a successful verify-only message. The unit number and register name can only be edited outside production, because the switch verifies them. The production key is kept in AndroidKeyStore, the `.p12` file and its password are not. Sales of the two environments share the tables, separated by the `playground` column.

### Updates

The button in the settings (`Update`) reads the latest GitHub release, so the repository has to stay public under its name, and each release needs one APK and a higher `versionCode`. It checks the SHA-256 given by GitHub and hands the APK to the system installer, which checks the signing key. GitHub's servers use roots that Android 5.1 may not know, so they are bundled (`app/assets/*.pem`) and trusted for updates only. If GitHub moves to another authority, tills with the old roots have to be updated over adb.

### Device specifics

- `Printer` calls the SUNMI printer service directly over Binder, using call codes read from the installed service version 3.2.4. `Receipt` draws the receipt as a 384 px wide black and white bitmap, because of Czech characters. Text is always bold, thin strokes print too pale.
- `Pin` protects only the settings. A forgotten PIN is removed with `adb shell am broadcast -n cz.cink.app/.PinResetReceiver`.
- Android 5.1 garbles Wi-Fi names with emoji when it saves them. `tools/emoji-wifi` works around it by giving the name as hex. WPA3-only networks do not work at all.
- `adb logcat -c` hangs when the terminal is not connected, and its USB connection drops often. Check `adb get-state` first.
