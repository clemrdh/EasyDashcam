# Goke GK7206 camera support

This experimental Android client is a separate Gradle module. The default build still targets the original GPSOCKET camera. Enable `:goke` with `-Pgoke` for the camera below. The UI is currently in French.

## Compatibility report

| Item | Observed value |
| --- | --- |
| Camera | Aftermarket integrated DVR for Toyota Corolla E210, sold for use with Viidure |
| Model | `GK7206V10-FV-CARDV` |
| Board / product | `Hi.G0.G610.GNR0.C4395` / `GNR0` |
| Firmware | `1.0.1.9.20260920` |
| Wi-Fi | `GKDVR_xxxxxx` at `192.168.0.1` |
| Android client | `0.3.0-goke-6` (9), Android 8+ on ARM32 or ARM64 |

The owner reported a working live preview with Goke 5 and a working SD gallery after the Goke 6 update. This report covers one unit. Rear media, every playback format, downloads and individual settings still need separate device confirmation. Phone model and Android version were unavailable.

## Using the camera

With the vehicle parked, close other camera apps and join the camera's Wi-Fi. Stay connected when Android reports no internet. The camera uses unencrypted HTTP and RTSP. Only use the client on a trusted camera hotspot.

- **Direct** queries `/cgi-bin/hisnet/getcamchnl.cgi?-camid=0`. The observed stream at `rtsp://192.168.0.1:554/livestream/1` is H.265, 1024 × 576 at 22 fps. Auto tries TCP first and falls back to UDP. The software decoder handles video only.
- **Galerie** opens the front or rear folder under `/sd/` directly. It accepts both HTML links and text listings with a trailing asterisk after `.TS`. If needed, it tries the read-only, paginated `getdirfilelist.cgi` endpoint and retries HTTP. It never stops recording to list files. Try an older, completed clip first.
- Previews use in-memory thumbnails. Media3 plays stored video subject to device codec support. Explicit downloads go to `Downloads/EasyDashcam` on Android 10+ or app-private storage on Android 8–9.
- **Réglages** reads camera information and advertised choices. Changes require user confirmation. Before writing, the app verifies the model, current value and allowed choices, then reads the value back. The UI provides no delete, format or firmware actions.

## Build and test

Use Linux x86-64, a JDK (tested with 21), Android SDK platforms 35 and 36, NDK r27d, GCC, GNU Make, curl, tar and xz. Set `JAVA_HOME` and `ANDROID_HOME`, then run from the repository root.

```sh
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.3.13750724"
bash goke/native/build.sh
./gradlew -Pgoke :goke:ktlintCheck :goke:detekt :goke:assembleDebug :goke:lintDebug :goke:testDebugUnitTest
```

The native script builds both Android ABIs and the host libraries used by the JVM tests. It checks the SHA-256 of [FFmpeg 8.1.4](https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz) before extraction. To use an existing archive, set `FFMPEG_ARCHIVE` to its absolute path. Set `JOBS` to control parallelism. Repeat the native step after cleaning `goke/build/`.

The APK is at `goke/build/outputs/apk/debug/goke-debug.apk`. Its application ID, `com.juanm.easydashcam.goke5`, preserves the Goke 5 upgrade path for builds signed with the same key. It can coexist with the default Easy Dashcam app. The debug variant uses local debug signing and disables debugging.

The tests use a loopback RTSP server and synthetic red frames. To regenerate the fixtures, run `python3 goke/native/fixture.py` and `bash goke/native/poster_fixture.sh` with a local FFmpeg CLI supporting libx264 and libx265. Neither encoder is included in the Android build.

## Sources and licenses

The module uses the [project license](../LICENSE). The JNI libraries link unmodified FFmpeg (LGPL 2.1 or later) with networking disabled. The pinned source, build options and JNI entry points are in [the build script](native/build.sh), [decoder.c](native/decoder.c) and [posters.c](native/posters.c). AndroidX Media3 is Apache 2.0 licensed.

The HiSNET requests follow camera responses and public examples in [MyTvsDashcam](https://github.com/Vijay-S-2005/MyTvsDashcam/blob/1bde33dbca2f2486dfa1372128c32c3548df5f89/app/src/main/java/com/mytvs/dashcam/net/CameraClient.kt) and [ActionCam](https://github.com/TheNitek/ActionCam).
