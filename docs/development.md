# Development

## Building the APK

**With GitHub:** put this folder in a repository. The "Build APK" workflow runs on every push; download
`rimokon-apk` from the finished run on the Actions tab, unzip it and open the APK on the phone.

**With Android Studio:** open this folder and press Run.

**On the command line** (JDK 17 and the Android SDK): `./gradlew assembleDebug`

Builds in this repository are signed with a private key from its secrets (`RELEASE_KEYSTORE_BASE64`,
`RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`). All others use `app/debug.keystore`, which is
public, so they don't install over the official ones.

## Releases

Publish a release on GitHub with a tag like `v2.25`, the same number as `versionName`. The "Build APK" workflow
builds the APK and attaches it. The app finds it under Settings > Update.

## Code

- `core/`: API client, JSON, network search. Plain Kotlin, covered by the unit tests.
- `Player.kt`: connection and state, updated live through Beefweb's event stream.
- `PlaybackService.kt`: lock screen, notification, headset buttons, volume keys.
- `ui/`: the screens. No libraries besides Android itself.
