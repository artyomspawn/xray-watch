# Xray Watch 0.1.6

**Русский** · [English](README.en.md)

Самостоятельный клиент Xray для Wear OS с локальными HTTP и SOCKS5-прокси. Основа форка — v2rayNG 2.4.3 и AndroidLibXrayLite.

## Установка на часы

Скачайте APK из [Releases](https://github.com/artyomspawn/xray-watch/releases). Для установки нужны Wear OS 3 или новее и доступ к ADB.

| Файл | Устройство |
|---|---|
| `XrayWatch_0.1.6_armeabi-v7a.apk` | Часы с поддержкой 32-битных приложений ARM, включая SM-L715F |
| `XrayWatch_0.1.6_arm64-v8a.apk` | Часы с поддержкой 64-битных приложений ARM |
| [`XrayWatch_Phone_0.1.3.apk`](https://github.com/artyomspawn/xray-watch/releases/tag/phone-v0.1.3) | Android-телефон для передачи подписки или профиля на часы |

В сессии ADB на часах команда `getprop ro.product.cpu.abilist` покажет поддерживаемые ABI. С компьютера установите подходящий APK командой `adb install -r ПУТЬ_К_APK`. Для установки через aShell You скопируйте выбранный файл из `Download` в `/data/local/tmp` и передайте его путь в `pm install -r`.

Это отладочная сборка для ручной установки. Работа ARM64 проверена при сборке и анализе APK. Запуск на часах ARM64 ещё предстоит проверить.

## Плитка на часах

Смахните циферблат влево, пролистайте плитки до «Добавить плитки» и выберите **Xray Watch**. Нажмите «Подключить» или «Отключить» на плитке. Она открывает Xray Watch и выполняет нужное действие с выбранным профилем. Если профиля ещё нет, откроется экран импорта.

## Импорт с телефона

1. Установите подходящий APK на часы и `XrayWatch_Phone_0.1.3.apk` на телефон.
2. Откройте Xray Watch на часах и нажмите «Импорт с телефона». На телефоне можно также открыть компаньон вручную или передать ссылку в него через системное «Поделиться».
3. Вставьте HTTPS-ссылку на подписку или ссылку `vless://`. Для QR-кода нажмите «Сканировать QR-код», для файла нажмите «Выбрать текстовый файл». Проверьте ссылку и нажмите «Отправить на часы».
4. Для подписки на часах откройте «Серверы», выберите ноду и нажмите кнопку питания. Успешная проверка показывает «Локальный прокси готов» и время HTTPS-запроса через `gstatic.com`.

Оба приложения подписаны одним сертификатом и взаимодействуют через Wear OS Data Layer на сопряжённой паре устройств с Google Play services. Оставьте Xray Watch открытым на часах до окончания передачи. Подтверждение на телефоне приходит после сохранения профиля часами.

При первом открытии сканера сервисы Google Play могут загрузить модуль QR. Для этого телефону нужен интернет.

## Форматы и обновление

Поддерживается одна активная подписка HTTPS, которая выдаёт текстовый список ссылок или его Base64-представление. В список включаются VLESS Reality TCP/RAW, с пустым `flow` или `xtls-rprx-vision`. Системные параметры и маршрутизация из подписки не загружаются. URL и профили хранятся в приватном каталоге часов.

«Обновить подписку» доступно при выключенном локальном прокси. Последний рабочий список сохраняется при ошибке, а выбранная нода сохраняется, пока она остаётся в обновлённом списке.

## Импорт через aShell You

Если на часах недоступна передача через Data Layer, загрузите в `Download` текстовый файл `profile.txt` с одной HTTPS- или VLESS-ссылкой. В aShell You выполните в сессии часов:

```sh
run-as io.github.xraywatch.app sh -c 'mkdir -p files && umask 077 && cat > files/incoming-profile.part && mv files/incoming-profile.part files/incoming-profile.txt' < /sdcard/Download/profile.txt
```

В Xray Watch нажмите «Файл через ADB». При ошибке действующий набор профилей сохраняется.

HTTP CONNECT слушает `127.0.0.1:10809`, SOCKS5 — `127.0.0.1:10808`.

## Собрать debug APK

Нужны JDK 21, Android SDK Platform 37.1 и Build Tools 37.0.0. Gradle 9.9.2 скачивается wrapper-скриптом с проверкой SHA-256. NDK для модуля Watch не нужен: используется проверенный AAR.

```sh
bash tools/fetch-watch-aar.sh
cd V2rayNG
./gradlew :watch:testDebugUnitTest :watch:lintDebug :watch:assembleDebug :watch-phone:testDebugUnitTest :watch-phone:lintDebug :watch-phone:assembleDebug
```

В Windows выполните `fetch-watch-aar.sh` через Git Bash, затем используйте `gradlew.bat`. APK появляются в `build/outputs/apk/debug/` модулей `watch` и `watch-phone`. Workflow **Xray Watch** собирает отдельные APK для ARMv7 и ARM64, компаньон и файл контрольных сумм SHA-256.

[Аудит](docs/UPSTREAM_AUDIT.md) · [Архитектура](docs/ARCHITECTURE.md) · [Интерфейс](docs/UI_SPEC.md) · [ADB](docs/ADB_RECOVERY.md) · [Проверки](docs/TEST_REPORT.md)

Исходники форка распространяются по GPL-3.0. Лицензия AndroidLibXrayLite — LGPL-3.0, Xray-core — MPL-2.0. Ссылки на закреплённые версии и лицензии указаны в аудите.

[Исходный README v2rayNG](README_UPSTREAM.md)
