# Rimokon for foobar2000

*Rimokon* (リモコン) is Japanese for remote control.

An Android remote for foobar2000. Unofficial; not affiliated with the authors of foobar2000 or Beefweb.

Needs Android 8.0 or later, and [Rimokon Server](https://github.com/damsmcfly/rimokon-server/tree/library) on the
computer: a plugin for foobar2000, based on [Beefweb](https://github.com/hyperblast/beefweb) by Hyperblast.

## On the computer

1. Install [Rimokon Server](https://github.com/damsmcfly/rimokon-server/tree/library) in foobar2000.
2. Add your music directories in its settings (needed for Folders).
3. If the phone can't connect, allow port 8890 through the computer's firewall.

The app also works with the official Beefweb 0.9 or later, but without the Albums, Artists, Genres, Composers,
Recently added and Search views, and covers in Folders need some setup. DeaDBeeF has Beefweb as well, but that is untested.

## Releases

Publish a release on GitHub with a tag like `v2.25`, the same number as `versionName`. The "Build APK" workflow
builds the APK and attaches it. The app finds it under Settings > Update.

## Building the APK

**With GitHub:** put this folder in a repository. The "Build APK" workflow runs on every push; download
`rimokon-apk` from the finished run on the Actions tab, unzip it and open the APK on the phone.

**With Android Studio:** open this folder and press Run.

**On the command line** (JDK 17 and the Android SDK): `./gradlew assembleDebug`

Builds in this repository are signed with a private key from its secrets (`RELEASE_KEYSTORE_BASE64`,
`RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`). All others use `app/debug.keystore`, which is
public, so they don't install over the official ones.

## Security

Rimokon Server uses plain HTTP, so its password can be read by others on the same network. Don't expose port 8890
to the internet; use a VPN or an HTTPS reverse proxy (https:// addresses work). Passwords are
stored in the app's private storage and excluded from backups.

## Code

- `core/`: API client, JSON, network search. Plain Kotlin, covered by the unit tests.
- `Player.kt`: connection and state, updated live through Beefweb's event stream.
- `PlaybackService.kt`: lock screen, notification, headset buttons, volume keys.
- `ui/`: the screens. No libraries besides Android itself.
