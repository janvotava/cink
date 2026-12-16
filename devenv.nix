{ pkgs, lib, ... }:

let
  # Only the two SDK parts the build needs. No Gradle, no Android Studio: tools/build.sh
  # calls aapt2, javac, d8 and apksigner directly. adb comes from nixpkgs (android-tools).
  sdk = pkgs.androidenv.composeAndroidPackages {
    platformVersions = [ "34" ];
    buildToolsVersions = [ "34.0.0" ];
    includeEmulator = false;
    includeSystemImages = false;
    includeSources = false;
    includeNDK = false;
    includeCmake = false;
  };
in
{
  packages = [
    pkgs.android-tools
    pkgs.jdk17_headless
    pkgs.python3
  ];

  env.ANDROID_BUILD_TOOLS = "${lib.head sdk.build-tools}/libexec/android-sdk/build-tools/34.0.0";
  env.ANDROID_JAR = "${lib.head sdk.platforms}/libexec/android-sdk/platforms/android-34/android.jar";

  scripts.cink-build.exec = ''exec "$DEVENV_ROOT/tools/build.sh" "$@"'';
  scripts.cink-test.exec = ''exec "$DEVENV_ROOT/tools/test.sh" "$@"'';
  scripts.cink-install.exec = ''exec "$DEVENV_ROOT/tools/install.sh" "$@"'';

  # tools/signing.sh reads .env only where it is needed.
  dotenv.disableHint = true;

  enterTest = "cink-test";
}
