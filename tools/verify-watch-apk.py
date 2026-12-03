"""Check the signed APK and its manifest decoded from the same APK by apkanalyzer."""

import sys
import xml.etree.ElementTree as ET
import zipfile


ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "io.github.xraywatch.app"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def main(apk, manifest, mode=""):
    with zipfile.ZipFile(apk) as archive:
        libraries = {
            entry for entry in archive.namelist()
            if entry.startswith("lib/") and entry.endswith(".so")
        }
        gojni = "lib/armeabi-v7a/libgojni.so"
        require(gojni in libraries, "The ARMv7 Xray JNI library is missing")
        require(all(lib.startswith("lib/armeabi-v7a/") for lib in libraries), libraries)
        require(not any("libhev" in lib.lower() or "tun2socks" in lib.lower() for lib in libraries), libraries)
        elf_header = archive.read(gojni)[:20]
        require(elf_header[:6] == b"\x7fELF\x01\x01" and elf_header[18:20] == b"\x28\x00",
                "libgojni.so must be little-endian 32-bit ARM ELF")

    root = ET.parse(manifest).getroot()
    require(root.get("package") == PACKAGE, "Unexpected application ID")
    names = {node.get(ANDROID + "name") for node in root.iter()}
    feature = root.find(f'./uses-feature[@{ANDROID}name="android.hardware.type.watch"]')
    require(feature is not None and feature.get(ANDROID + "required") == "true", "Missing watch feature")
    app = root.find("application")
    icon = app.get(ANDROID + "icon")
    require(icon is not None and icon == app.get(ANDROID + "roundIcon"), "Missing round launcher icon")
    standalone = app.find(f'./meta-data[@{ANDROID}name="com.google.android.wearable.standalone"]')
    require(standalone is not None and standalone.get(ANDROID + "value") == "true", "Missing standalone metadata")
    activities = [activity.get(ANDROID + "name") for activity in app.findall("activity")
                  if activity.get(ANDROID + "exported") == "true"]
    require(activities in [[".WatchActivity"], [PACKAGE + ".WatchActivity"]], "Unexpected exported activity")
    require(("android.permission.WRITE_SECURE_SETTINGS" in names) == (mode == "--system-proxy"),
            "Unexpected settings permission for this build")
    require(not any("vpnservice" in (name or "").lower() or "bind_vpn_service" in (name or "").lower()
                    for name in names), "Unexpected VPN component")
    services = app.findall("service")
    require(len(services) == 1, "Expected exactly one app service")
    service = services[0]
    require(service.get(ANDROID + "name") in {".CoreProxyOnlyService", PACKAGE + ".CoreProxyOnlyService"}
            and service.get(ANDROID + "exported") == "false"
            and service.get(ANDROID + "foregroundServiceType") in {"specialUse", "0x40000000", "1073741824"},
            "Unexpected proxy service declaration")
    print("Wear manifest and native APK contents verified")


if __name__ == "__main__":
    main(*sys.argv[1:])
