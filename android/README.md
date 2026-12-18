# GRID.FM for Android

An Android app (phones and tablets, Android 8.0+) for the GRID.FM radio player.

The app shows the same web UI as the site — the repository's `index.html` is
copied into the app when it is built, so there is one UI to maintain — but the
audio is played natively with [Media3 / ExoPlayer](https://developer.android.com/media/media3)
instead of by the web page. That gives you what a radio app needs on a phone:

- **Background playback** — keeps playing with the screen off or while you use other apps.
- **Notification and lock-screen controls** — play/pause, previous/next station, the
  station's logo and, when the station sends it, the song that's playing. Bluetooth
  headsets, car stereos and Android Auto-style controls work too.
- **Wi-Fi and mobile data** — streams play over whichever network the phone is using.
  When the phone moves between Wi-Fi and mobile data, the app reconnects over the new
  network straight away. If the signal drops (a tunnel, a lift), it keeps retrying for up
  to 5 minutes, and with no network at all it waits for one instead of giving up.
- **Plays nicely with other audio** — pauses for calls and other apps, ducks for
  navigation prompts, and pauses when headphones are unplugged.
- **`http://` stations** — many stations still stream without HTTPS; the app allows them
  (a browser on an HTTPS site can't).
- Volume keys control the radio, Back closes panels and then sends the app to the
  background without stopping the music, and "Share station" opens Android's share sheet.

Streaming uses data: roughly 60 MB an hour at 128 kbps. On mobile data, pick
lower-bitrate stations (the bitrate filter in Browse) if your plan is limited.

## Build

You need either **Android Studio** (easiest) or a JDK 17+ with the Android SDK.

**Android Studio:** *File → Open…*, choose this `android` folder, wait for the Gradle
sync, plug in your phone (with USB debugging on) or start an emulator, and press **Run**.

**Command line** (with `ANDROID_HOME` pointing at the Android SDK):

```bash
cd android
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it with
`adb install app/build/outputs/apk/debug/app-debug.apk`, or copy it to the phone and
open it (allow "install unknown apps" when asked).

**Without installing anything:** every push that touches the app or `index.html` runs
the *Android app* GitHub Actions workflow, which builds the debug APK and attaches it
to the run as the `gridfm-debug-apk` artifact.

### Release builds

`./gradlew assembleRelease` builds a minified release APK. To install it or publish it
on Google Play it must be signed with your own key — see
[Sign your app](https://developer.android.com/studio/publish/app-signing). Never commit
the keystore (the `.gitignore` here excludes `*.jks` and `*.keystore`).

### Versions

The app targets Android 16 (API 36) with Android Gradle Plugin 8.13, Kotlin 2.2 and
Media3 1.11. Lint suggests API 37 and `androidx.core` 1.20; both need Android Gradle
Plugin 9, a larger upgrade left for later.

## How it fits together

| File | Role |
|---|---|
| `MainActivity.kt` | Hosts the WebView. Serves the bundled `index.html` from `https://appassets.androidplatform.net` (so storage and `fetch` behave as on the web), keeps the page clear of the status bar, notch and keyboard, opens station homepages in the browser, and handles Back. |
| `WebBridge.kt` | `window.GridFMNative` in the page: `play`, `stop`, `setVolume`, `getState`, `copyText`, `share`. |
| `PlaybackService.kt` | Media3 `MediaSessionService`: the player, the media notification and lock-screen controls, previous/next routed back to the page's station list. |
| `RadioEngine.kt` | Tries each stream URL in turn, reconnects after drops and network changes, waits out dead zones, and reports status to the page. |
| `RadioHub.kt` | Connects the page and the service, and remembers what's playing so a reopened app shows it. |

`index.html` detects the app by the presence of `window.GridFMNative`. When it is there,
it hands playback to the app and receives events through `window.gridfmNative.onEvent`;
in a browser nothing changes. The audio visualizer shows its idle animation in the app,
since the audio no longer passes through the page.
