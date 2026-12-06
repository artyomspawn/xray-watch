# Xray Watch 0.1.5

[Русский](README.md) · **English**

A standalone Xray client for Wear OS with local HTTP and SOCKS5 proxies. Based on v2rayNG 2.4.3 and AndroidLibXrayLite.

## Install on your watch

Download an APK from [Releases](https://github.com/artyomspawn/xray-watch/releases). Installation requires Wear OS 3 or later and ADB access.

| File | Device |
|---|---|
| `XrayWatch_0.1.5_armeabi-v7a.apk` | Watches that support 32-bit ARM apps, including the tested SM-L715F |
| `XrayWatch_0.1.5_arm64-v8a.apk` | Watches that support 64-bit ARM apps |
| [`XrayWatch_Phone_0.1.3.apk`](https://github.com/artyomspawn/xray-watch/releases/tag/phone-v0.1.3) | Android phone used to send a subscription or profile to the watch |

Run `getprop ro.product.cpu.abilist` in the watch's ADB shell to list its supported ABIs. From a computer, install the matching APK with `adb install -r PATH_TO_APK`. From aShell You, copy the APK from `Download` to `/data/local/tmp` and pass that path to `pm install -r`.

These are debug builds for sideloading. The ARM64 APK passed build and package checks. It still needs testing on a physical ARM64 watch.

## Import from your phone

1. Install the matching watch APK and `XrayWatch_Phone_0.1.3.apk` on your phone.
2. Open Xray Watch on your watch and tap **Import from phone**. You can also open the phone companion or share a link to it from Android's share menu.
3. Paste an HTTPS subscription URL or a `vless://` link. Tap **Scan QR code** to read a QR code or **Choose a text file** to import a file. Review the link and tap **Send to watch**.
4. For a subscription, open the server list, choose a server and tap the power button. A successful check shows the proxy status and the time of an HTTPS request through `gstatic.com`.

The watch and phone apps use Wear OS Data Layer on a paired device with Google Play services. Both APKs must have the same signing certificate. Keep Xray Watch open during the transfer. The companion confirms when the watch saves the profile.

Google Play services may download the QR scanning module on first use. The phone needs an internet connection for this download.

## Supported profiles

The watch accepts one active HTTPS subscription with a plain-text or Base64 list of VLESS Reality TCP/RAW links. Supported flows are empty and `xtls-rprx-vision`. Subscriptions supply server profiles. The watch stores the URL and profiles in its private app directory.

Stop the proxy before refreshing a subscription. If a refresh fails, the watch keeps the last working list. It keeps the selected server if that server is in the refreshed list.

## Import with ADB

If Data Layer is unavailable, put a file named `profile.txt` containing one HTTPS or VLESS link in the watch's `Download` folder. Run this in the watch's ADB shell.

```sh
run-as io.github.xraywatch.app sh -c 'mkdir -p files && umask 077 && cat > files/incoming-profile.part && mv files/incoming-profile.part files/incoming-profile.txt' < /sdcard/Download/profile.txt
```

In Xray Watch, tap **ADB file**. A failed import keeps your current profiles.

The HTTP CONNECT proxy listens at `127.0.0.1:10809` and the SOCKS5 proxy at `127.0.0.1:10808`.

## System proxy and Gemini

The watch owner confirmed that Gemini worked on the SM-L715F over the watch's own Wi-Fi with the system HTTP proxy active. If Xray Watch asks for permission, run this once in the watch's ADB shell.

```sh
pm grant io.github.xraywatch.app android.permission.WRITE_SECURE_SETTINGS
```

Restart Xray Watch with the power button, wait for the system HTTP proxy status, and open Gemini. Updates signed with the same certificate keep the permission. Compatibility with LTE and other firmware still needs testing. On a normal stop, the app restores the previous network settings before closing its local proxy.

If Xray Watch asks you to restore network settings, open the app and tap **Restore network**. See [ADB recovery instructions in Russian](docs/ADB_RECOVERY.md) for force-stop recovery.

## Build debug APKs

The build requires JDK 21, Android SDK Platform 37.1 and Build Tools 37.0.0. The wrapper downloads Gradle 9.9.2 and verifies its SHA-256 digest. The watch module uses a verified prebuilt AAR.

```sh
bash tools/fetch-watch-aar.sh
cd V2rayNG
./gradlew :watch:testDebugUnitTest :watch:lintDebug :watch:assembleDebug :watch-phone:testDebugUnitTest :watch-phone:lintDebug :watch-phone:assembleDebug
```

On Windows, run the fetch script in Git Bash and use `gradlew.bat`. The builds appear under each module's `build/outputs/apk/debug/` directory. The **Xray Watch** workflow produces separate ARMv7 and ARM64 watch APKs, the phone companion and SHA-256 checksums.

Xray Watch is licensed under [GPL-3.0](LICENSE). AndroidLibXrayLite uses LGPL-3.0 and Xray-core uses MPL-2.0. See the [upstream audit](docs/UPSTREAM_AUDIT.md) for pinned revisions and [the upstream v2rayNG README](README_UPSTREAM.md) for the original project.
