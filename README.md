# Xray Watch 0.1.2

Самостоятельный Wear OS клиент локального прокси Xray. Приложение часов собирается для ARMv7, компаньон — для Android-телефона. Основа форка — v2rayNG 2.4.3 и его AndroidLibXrayLite.

## Импорт с телефона

1. Установите APK `XrayWatch_0.1.2_armeabi-v7a.apk` на часы поверх предыдущей версии. Установите `XrayWatch_Phone_0.1.2.apk` на сопряжённый Android-телефон.
2. Откройте Xray Watch на часах и нажмите «Импорт с телефона». На телефоне можно также открыть компаньон вручную или передать ссылку в него через системное «Поделиться».
3. Вставьте HTTPS-ссылку на подписку или ссылку `vless://`. Для текстового файла нажмите «Выбрать текстовый файл». Нажмите «Отправить на часы».
4. Для подписки на часах откройте «Серверы», выберите ноду и нажмите кнопку питания. Успешная проверка показывает «Локальный прокси готов» и время HTTPS-запроса через `gstatic.com`.

Оба приложения подписаны одним сертификатом и взаимодействуют через Wear OS Data Layer на сопряжённой паре устройств с Google Play services. Оставьте Xray Watch открытым на часах до окончания передачи. Подтверждение на телефоне приходит после сохранения профиля часами.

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
./gradlew :watch:testDebugUnitTest :watch:lintDebug :watch:assembleDebug :watch-phone:lintDebug :watch-phone:assembleDebug
```

В Windows выполните `fetch-watch-aar.sh` через Git Bash, затем используйте `gradlew.bat`. APK появляются в `build/outputs/apk/debug/` модулей `watch` и `watch-phone`. Workflow **Xray Watch ARMv7** прикладывает оба APK и их SHA-256 к запуску CI.

[Аудит](docs/UPSTREAM_AUDIT.md) · [Архитектура](docs/ARCHITECTURE.md) · [Интерфейс](docs/UI_SPEC.md) · [ADB](docs/ADB_RECOVERY.md) · [Проверки](docs/TEST_REPORT.md)

Исходники форка распространяются по GPL-3.0. Лицензия AndroidLibXrayLite — LGPL-3.0, Xray-core — MPL-2.0. Ссылки на закреплённые версии и лицензии указаны в аудите.

[Исходный README v2rayNG](README_UPSTREAM.md)
