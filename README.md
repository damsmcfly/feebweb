# Rimokon for foobar2000

*Rimokon* (リモコン) is Japanese for remote control.

An Android remote for foobar2000, using the HTTP API of the
[Beefweb](https://github.com/hyperblast/beefweb) plugin. Unofficial; not affiliated with
the authors of foobar2000 or Beefweb. DeaDBeeF has Beefweb as well, but that is untested.

Android 8.0 or later. Beefweb 0.9 or later is recommended: older versions have no cover art and no queue.

## On the computer

1. Install Beefweb in foobar2000.
2. In its settings, allow remote connections and add your music folders (needed for Folders).
3. If the phone can't connect, allow port 8880 through the computer's firewall.

The Albums, Artists, Genres, Composers, Recently added and Search views, and covers in Folders without any setup, need a version of Beefweb with media
library support: [damsmcfly/beefweb](https://github.com/damsmcfly/beefweb/tree/library). Everything else works
with the official one too.

## Releases

Publish a release on GitHub with a tag like `v2.22`, the same number as `versionName`. The "Release" workflow
builds the APK and attaches it. The app finds it under Settings > Update.

## Building the APK

**With GitHub:** put this folder in a repository. The "Build APK" workflow runs on every push; download
`rimokon-apk` from the finished run on the Actions tab, unzip it and open the APK on the phone.

**With Android Studio:** open this folder and press Run.

**On the command line** (JDK 17 and the Android SDK): `./gradlew assembleDebug`

`app/debug.keystore` is a throwaway key which lets new builds install over old ones. It is not secret.
Use a private key of your own if you publish the app.

## Security

Beefweb uses plain HTTP, so its password can be read by others on the same network. Don't expose port 8880
to the internet; use a VPN or an HTTPS reverse proxy (https:// addresses work). Passwords are
stored in the app's private storage and excluded from backups.

## Code

- `core/`: API client, JSON, network search. Plain Kotlin, covered by the unit tests.
- `Player.kt`: connection and state, updated live through Beefweb's event stream.
- `PlaybackService.kt`: lock screen, notification, headset buttons, volume keys.
- `ui/`: the screens. No libraries besides Android itself.
