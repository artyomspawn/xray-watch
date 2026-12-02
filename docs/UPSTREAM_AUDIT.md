# Аудит upstream

| Компонент | Закреплённая версия |
| --- | --- |
| [v2rayNG](https://github.com/2dust/v2rayNG/tree/721cc79507943dad47f492c506881846a378e4b0), GPL-3.0 | `2.4.3`, `721cc79507943dad47f492c506881846a378e4b0` |
| [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite/tree/e23aca42e775ea9c31dc4e37a3472927caa3b9cf), LGPL-3.0 | `v26.11.26`, `e23aca42e775ea9c31dc4e37a3472927caa3b9cf` |
| [Xray-core](https://github.com/XTLS/Xray-core/tree/676eaf66f8f0), MPL-2.0 | `v26.11.9`, `676eaf66f8f0` из `AndroidLibXrayLite/go.mod` |
| HEV, Apache-2.0 | `75dbc1e9ace6c70d3d1b94df7c283efe1de7effc`, используется контрольной сборкой v2rayNG |
| Сборка | Gradle 9.9.2, AGP 9.5.1, Kotlin 2.4.21, SDK 37.1, upstream CI JDK 21, NDK 30.0.16248370 для HEV |

[Эталонный F-Droid ARMv7 APK](https://github.com/2dust/v2rayNG/releases/tag/2.4.3) совпал с хешем GitHub API `0625d455ac9e0c8f58a1354ea07c2eef9d7d3c9c981f7e4da04ca110ea3f0ba1`. В нём семь ARMv7 библиотек, включая обе HEV, libgojni, MMKV и библиотеки UI/камеры. AAR из [v26.11.26](https://github.com/2dust/AndroidLibXrayLite/releases/tag/v26.11.26) прошёл проверку SHA-256 `7d428665a2c56f6f9beefe3b18e785af1100cc0dc1da39fbfc0691bff7526859`. В AAR четыре ABI. Модуль часов фильтрует их при упаковке.

| Upstream | Решение для Watch |
| --- | --- |
| `service/CoreProxyOnlyService.kt` → `core/CoreServiceManager.kt` → `CoreNativeManager.kt` | Служба часов использует тот же JNI API `Seq`, `Libv2ray`, `CoreController`. Параметр дескриптора равен 0, как в Proxy only. |
| `LauncherManager.kt`, `CoreVpnService.kt`, `TProxyService.kt`, `CoreRootService.kt`, пакеты root, `compile-hevtun.sh` | Содержат разветвление режимов, `VpnService`, `protect`, TUN, HEV и root/iptables. Android-модуль часов компилируется отдельно и не зависит от `:app`. |
| `fmt/VlessFmt.kt`, `fmt/FmtBase.kt`, `core/CoreOutboundBuilder.kt` | Из них выделена интерпретация полей VLESS Reality TCP/RAW. Полный парсер и редактор v2rayNG обслуживают гораздо больше протоколов и зависят от UI/настроек телефона. |
| `assets/v2ray_config.json`, `v2ray_config_with_tun.json` | Watch формирует два локальных входа с явным loopback и ровно один VLESS-выход. Общая маршрутизация и DNS остались в исходном модуле и в Xray. |
| Phone/TV UI, MMKV, work/scheduling, камера | Watch использует Wear Compose и один приватный файл профиля. У Watch собственный manifest, идентификатор приложения и явные внутренние интенты. |

Shizuku и примеры Wear-прокси рассмотрены как механизмы управления глобальными настройками. Код и ресурсы сторонних референсов в Watch не используются.

Для контрольной сборки F-Droid checkout остаётся на теге `2.4.3`. В Linux выполните `git submodule update --init --recursive`, укажите `NDK_HOME` из таблицы, запустите `bash compile-hevtun.sh` и перенесите `libs/` в `V2rayNG/app/`. Загрузите указанный AAR в `V2rayNG/app/libs/` с проверкой SHA-256. Из `V2rayNG/` выполните `./gradlew -PABI_FILTERS=armeabi-v7a :app:assembleFdroidDebug`. В локальной проверке Windows оба бинарника HEV собраны напрямую через `ndk-build.cmd` с ARMv7, API 24 и теми же флагами компилятора/линковщика. Для исполняемого HEV использована цель `hev-socks5-tunnel-bin` из закреплённого подмодуля. Контрольная debug-сборка отличается подписью и настройками сборки от скачанного F-Droid APK.
