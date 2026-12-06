"""Check the signed APK and its manifest decoded from the same APK by apkanalyzer."""

import argparse
import xml.etree.ElementTree as ET
import zipfile


ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "io.github.xraywatch.app"
ELF_ABIS = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183)}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def main(apk, manifest, abi, system_proxy):
    with zipfile.ZipFile(apk) as archive:
        libraries = {
            entry for entry in archive.namelist()
            if entry.startswith("lib/") and entry.endswith(".so")
        }
        gojni = f"lib/{abi}/libgojni.so"
        require(gojni in libraries, f"The {abi} Xray JNI library is missing")
        require(all(lib.startswith(f"lib/{abi}/") for lib in libraries), libraries)
        require(not any("libhev" in lib.lower() or "tun2socks" in lib.lower() for lib in libraries), libraries)
        with archive.open(gojni) as library:
            elf_header = library.read(20)
        elf_class, machine = ELF_ABIS[abi]
        require(elf_header[:6] == b"\x7fELF" + bytes((elf_class, 1))
                and elf_header[18:20] == machine.to_bytes(2, "little"),
                f"libgojni.so must be little-endian {abi} ELF")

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
    require(("android.permission.WRITE_SECURE_SETTINGS" in names) == system_proxy,
            "Unexpected settings permission for this build")
    require(not any("vpnservice" in (name or "").lower() or "bind_vpn_service" in (name or "").lower()
                    for name in names), "Unexpected VPN component")
    services = {node.get(ANDROID + "name").rsplit(".", 1)[-1]: node for node in app.findall("service")}
    require(len(app.findall("service")) == 2 and services.keys() == {"CoreProxyOnlyService", "ProxyTileService"},
            "Expected the proxy service and tile provider")
    service = services["CoreProxyOnlyService"]
    require(service.get(ANDROID + "exported") == "false"
            and service.get(ANDROID + "foregroundServiceType") in {"specialUse", "0x40000000", "1073741824"},
            "Unexpected proxy service declaration")
    tile = services["ProxyTileService"]
    require(tile.get(ANDROID + "exported") == "true"
            and tile.get(ANDROID + "permission") == "com.google.android.wearable.permission.BIND_TILE_PROVIDER"
            and tile.find(f'./intent-filter/action[@{ANDROID}name="androidx.wear.tiles.action.BIND_TILE_PROVIDER"]') is not None,
            "Unexpected tile service declaration")
    print(f"Wear manifest and {abi} APK contents verified")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    parser.add_argument("manifest")
    parser.add_argument("--abi", choices=ELF_ABIS, default="armeabi-v7a")
    parser.add_argument("--system-proxy", action="store_true")
    main(**vars(parser.parse_args()))
