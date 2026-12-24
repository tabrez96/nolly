# Nolly

An Android home screen widget showing the balance of your nol cards (Dubai public transport).

Unofficial and not affiliated with RTA. "nol" is RTA's brand.

![Widget themes: default and Nothing, dark and light, with sample balances](docs/widget-themes.png)

## Features

- Any number of cards, in the order you choose
- Dot-matrix look on Nothing and CMF phones, Material look elsewhere; light and dark
- Hold a card to the phone (NFC) to add or check it
- Balances under AED 7.50 shown in red, each with the time it was last checked

## How checking works

No public balance API was found, and RTA protects its balance search with reCAPTCHA. Nolly
opens RTA's own page with the tag ID filled in, **you tap Search**, and the app reads the result
and saves it. It does not check in the background. The balance on the card itself is locked, so
NFC is used only to read the card number.

Card details are stored only on the phone, and tag IDs are entered only on RTA's page.

## Build

Needs JDK 17 or later and the Android SDK (platform 36). Set `ANDROID_HOME`, then:

    ./gradlew assembleDebug testDebugUnitTest

The APK is written to `app/build/outputs/apk/debug/`. It runs on Android 8.0 and later.

Android only installs an update signed with the same key as the installed app. To keep one key
across computers, put it at `app/debug.keystore` (alias `androiddebugkey`, passwords `android`).
Git ignores it; never commit it.
