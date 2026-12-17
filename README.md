# Cink

A simple Android till for Czech electronic sales registration (EET 2.0). Type an amount, tap *Zaevidovat*, done. No account and no subscription. The user interface is in Czech.

- Registers sales directly with the tax office.
- Works offline and sends waiting sales later.
- Full and partial refunds.
- Receipts with your logo, one amount or several items.
- Fills in company details from ARES.
- Optional PIN for the settings.

## Supported

- Android 5.1 or newer
- Built-in printer in SUNMI terminals

## Install

Download the APK from the latest release and run `adb install -r cink-*.apk`. Later versions can be installed from the settings (*Zkontrolovat aktualizace*).

Cink starts in test mode. To register real sales, get a certificate (`.p12`) and an evidence unit number from the MOJE daně portal, enter both in the settings and switch to production.

## Build

With [devenv](https://devenv.sh):

```sh
devenv shell
cink-test       # tests
cink-install    # builds, installs over adb and starts the app
```

The first build creates a signing key in `.env`. Keep that file: without it an installed app cannot be updated without losing its sales.

## Licence

[MIT](LICENSE)
