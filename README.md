# pxdroid

**Early test version.** The engine was tested outside a phone. The app itself has not been tested on a phone yet.

Pixels with a Qualcomm chip, each with the Android version it was sold with, inside an ordinary Android app. No root, no flashing.

| Phone | Android | Status |
|---|---|---|
| Pixel, Pixel XL | 7.1 | works |
| Pixel 2, 2 XL | 8.0 | does not start yet: its screen service needs a real OpenGL ES 2 driver |
| Pixel 3, 3 XL, 3a, 3a XL | 9 | not tried; the same driver is missing |
| Pixel 4, 4 XL, 4a | 10 | not tried; needs a different virtual screen |
| Pixel 4a (5G), 5, 5a | 11 | not tried; needs a different virtual screen |

## What is and is not emulated
- The guest runs on a **virtual ARM64 board**, not on an emulated Snapdragon. Adreno, the modem, the camera and other Qualcomm parts are not there.
- The system is Google's official **Android Emulator image**, not the Pixel factory image. Google's page allows factory images only on your own Nexus or Pixel and forbids changing or passing them on. So Pixel-only apps are missing.
- Model name, layout size and on-screen buttons match the phone. The picture is drawn at 720×1280, because this kernel cannot reserve memory for a 1080p screen.
- **Internet**: the guest uses the phone's connection and sees it as mobile data. Services on the phone itself (localhost) are out of its reach. Your home network is not.
- **Sound**: speaker and microphone. **Camera**: back and front. The app asks for a permission when something in the guest first uses it.
- **Calls and SMS** are pretended, inside the guest only. When the guest calls or writes, the app offers to do it with the real phone.
- WebView draws pages with the processor: WebGL and other apps that need OpenGL ES 2 do not work.

## System files
Not included. The app downloads them once from `dl.google.com` and checks the SHA-256. Google's Android SDK license applies to them; do not pass them on.

## Build
1. `ANDROID_NDK=/path/to/ndk engine/build.sh` builds the engine (QEMU 11.1.0 with `engine/qemu-11.1.0-pxdroid.patch`).
2. `ANDROID_NDK=/path/to/ndk guest/build.sh` builds `guest-egl.bin`, the small library that lets WebView start (`guest/egl_shim.c`).
3. Set `sdk.dir` in `local.properties`, then `./gradlew assembleRelease`. Without your own key the APK is signed with the debug key: fine for testing, not for publishing.

## Release
`./publish.sh` creates the repository and a signing key, then pushes the tag. GitHub Actions builds the engine and the signed APK from this source and puts them in a release.

## Licenses
`libqemu.so` is QEMU, GPL-2.0, and statically links glib (LGPL-2.1), libffi (MIT), PCRE2 (BSD) and proxy-libintl (LGPL-2.0). The app starts it as a separate program. The license texts are inside the APK (`assets/licenses`), and every release carries the full engine source next to the APK.

The code was written with Claude (AI). Not connected to Google or Qualcomm.
