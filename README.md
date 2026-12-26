# Sticker Pocket

## One-time setup
1. Install Android Studio and open it once, so it installs the Android SDK.
2. In its SDK Manager, tick Android 16 (API 36) and accept the licences.

## Build
Open a terminal in VS Code (Terminal > New Terminal) and run one of these:
- `.\build-apk.bat` builds the APK: `app/build/outputs/apk/debug/app-debug.apk`
- `.\install-on-phone.bat` builds and installs it over USB (turn on USB debugging first)
- `.\build-play-store.bat` makes the `.aab` file for Google Play

They use Java from `.jdks/java-21` in your user folder if it is there.

## Where things are
- `app/src/main/java/...`: the app. `Ui.java` holds the colours, buttons and shared look.
- `app/src/main/assets/page.js`: finds stickers on TikTok's page
- `app/src/main/res`: icons and theme

## Keep private and backed up
`release.keystore` and `keystore.properties`. Without them you can't update the app on phones that have it.

`_old` holds the previous build files. The app doesn't use them.
