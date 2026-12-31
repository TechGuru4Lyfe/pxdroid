# pxdroid

**Early test version.** The engine was tested outside a phone. The app itself has not been tested on a phone yet.

Pixels with a Qualcomm chip, each with the Android version it was sold with, inside an ordinary Android app. No root, no flashing.

| Phone | Android | First start here* |
|---|---|---|
| Pixel, Pixel XL | 7.1 | under 2 minutes |
| Pixel 2, 2 XL | 8.0 | 1.5 minutes |
| Pixel 3, 3 XL, 3a, 3a XL | 9 | 3 minutes |
| Pixel 4, 4 XL, 4a | 10 | 3 to 4 minutes |
| Pixel 4a (5G), 5, 5a | 11 | about 6 minutes |

*On the computer where it was tested, with two processor cores. No times from a phone yet.

Every Android version was started and tried: touch, internet, sound, camera and an incoming call. Models that share a version differ only in name and screen shape; not each of the 14 was started by itself.

## What is and is not emulated
- The guest runs on a **virtual ARM64 board**, not on an emulated Snapdragon. Adreno, the modem, the camera and other Qualcomm parts are not there.
- The system is Google's official **Android Emulator image**, not the Pixel factory image. Google's page allows factory images only on your own Nexus or Pixel and forbids changing or passing them on. So Pixel-only apps are missing.
- Model name, layout size and on-screen buttons match the phone. The picture is drawn 720 pixels wide.
- **Graphics**: Android 8.0 and newer hand their OpenGL ES to this phone's own driver (`gl/renderer.cpp`, from tiramidroid). Vulkan is not there. Android 7.1 draws with the processor: WebGL and other apps that need OpenGL ES 2 do not work in it.
- The Google app in Android 10 and 11 listens for "OK Google", so pxdroid asks for the microphone soon after the start. You can refuse.
- **Internet**: the guest uses the phone's connection and sees it as mobile data. Services on the phone itself (localhost) are out of its reach. Your home network is not.
- **Sound**: speaker and microphone. **Camera**: back and front. The app asks for a permission when something in the guest first uses it.
- **Calls and SMS** are pretended, inside the guest only. When the guest calls or writes, the app offers to do it with the real phone.

## System files
Not included. The app downloads them once from `dl.google.com` and checks the SHA-256. Google's Android SDK license applies to them; do not pass them on.

## Build
1. `ANDROID_NDK=/path/to/ndk engine/build.sh` builds the engine (QEMU 11.1.0 with `engine/qemu-11.1.0-pxdroid.patch`).
2. `ANDROID_NDK=/path/to/ndk guest/build.sh` builds `guest-egl.bin`, the small library that lets WebView start (`guest/egl_shim.c`).
3. `ANDROID_NDK=/path/to/ndk gl/build.sh` builds `libpxgl.so` (needs git; fetches Google's gfxstream).
4. `ANDROID_HOME=/path/to/sdk guest/patience/build.sh` and then `guest/mkpx.py` make `px-disk.bin`: a small extra disk with the model's name and our startup additions. Google's image is not changed.
5. Set `sdk.dir` in `local.properties`, then `./gradlew assembleRelease`. Without your own key the APK is signed with the debug key: fine for testing, not for publishing.

## Release
`./publish.sh` creates the repository and a signing key, then pushes the tag. GitHub Actions builds the engine and the signed APK from this source and puts them in a release.

## Licenses
`libqemu.so` is QEMU, GPL-2.0, and statically links glib (LGPL-2.1), libffi (MIT), PCRE2 (BSD) and proxy-libintl (LGPL-2.0). The app starts it as a separate program. `libpxgl.so` contains decoders from Google's gfxstream (Apache-2.0). The license texts are inside the APK (`assets/licenses`), and every release carries the full engine source next to the APK.

The code was written with Claude (AI). Not connected to Google or Qualcomm.
