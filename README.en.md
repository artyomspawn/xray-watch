# Xray Watch Rust 0.2.0-beta1

[Русский](README.md) · **English**

[Download the beta](https://github.com/artyomspawn/xray-watch/releases/tag/v0.2.0-beta1). This is a separate Wear OS 3+ app with an orange icon. It can coexist with [Xray Watch 0.1.6](https://github.com/artyomspawn/xray-watch/releases/tag/v0.1.6). Only one app can own the system HTTP proxy at a time. Stop the active app with its power button before switching or uninstalling it.

## Install

1. On the watch, run `getprop ro.product.cpu.abilist` in an ADB shell. Choose XrayRust32.apk for armeabi-v7a or XrayRust64.apk for arm64-v8a. Copy the file to Download on the watch.
2. In the watch's ADB shell, run the command below. Substitute XrayRust64.apk if needed.

```sh
cp "/sdcard/Download/XrayRust32.apk" /data/local/tmp/xwr.apk && pm install -r /data/local/tmp/xwr.apk
```

3. For automatic system HTTP proxy setup, the following optional grant allows the beta to change secure settings. Skip it if you only need local proxy ports.

```sh
pm grant io.github.xraywatch.rust android.permission.WRITE_SECURE_SETTINGS
```

4. Install XrayRustPhone.apk on your paired Android phone. Open Xray Watch Rust on both devices and import your own VLESS Reality TCP/RAW link or HTTPS subscription. The companion accepts a link, text file or QR code. The watch can then work on its own.
5. Press the power button and check the status. Scroll down to check the system proxy. If the app was force-stopped, reopen it to restore the previous settings.

Local endpoints are HTTP 127.0.0.1:10909 and SOCKS5 127.0.0.1:10908. Apps can ignore the system proxy. There is no VPN, TUN or root requirement. The HTTPS check expects a 204 response from www.gstatic.com. Traffic totals include these checks. Subscription refresh is scheduled every 12 hours while charging and online, subject to Android scheduling.

## Build

The Android app is based on [Xray Watch](https://github.com/artyomspawn/xray-watch) and v2rayNG under GPLv3. See LICENSE. The included [xray-rust-mobile](https://github.com/aimalygin/xray-rust-mobile) Android AAR is unmodified, under MPL 2.0. [Core sources](https://github.com/aimalygin/xray-rust/tree/v0.11.0). Maven Central coordinate io.github.aimalygin:xray-rust-mobile:0.11.0. SHA-256 `fe9d2f14f2a44f5e14bfcd42a50e5c8e393f0c9178dcb61ce125fdcf77e48bbc`.

Use Android SDK 37.1 and Build Tools 37.0.0. Sign both builds with the same key. Add -PwearEmulator for x86_64.

```sh
./gradlew :watch:testDebugUnitTest :watch-phone:testDebugUnitTest :watch:assembleDebug :watch-phone:assembleDebug :watch:lintDebug :watch-phone:lintDebug
```
