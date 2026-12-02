# Xray Watch 0.1.1

Самостоятельный Wear OS клиент для проверки локального прокси Xray на ARMv7. Основа форка — v2rayNG 2.4.3 и его AndroidLibXrayLite. Пакет часов `io.github.xraywatch.app`, Android API 30 и выше.

## Первый запуск на Galaxy Watch

1. Установите debug APK через `adb install -r XrayWatch_0.1.1_armeabi-v7a.apk` или aShell You. При использовании aShell You перенесите файл в `Download`, скопируйте его в `/data/local/tmp/xraywatch.apk` и выполните `pm install -r /data/local/tmp/xraywatch.apk`.
2. В `Download` поместите UTF-8 файл `profile.txt` с одной вашей ссылкой VLESS Reality TCP. На ПК можно использовать `adb push profile.txt /sdcard/Download/profile.txt`. Ссылка должна содержать `security=reality`, `sni`, `fp` и `pbk`. Клиент принимает UUID, TCP/RAW, пустой `flow` или `xtls-rprx-vision`.
3. Перенесите файл во входящий каталог приложения командой ниже. В Xray Watch нажмите «Импорт профиля», затем кнопку питания. Успешный запуск показывает «Локальный прокси готов» и время запроса HTTPS через `gstatic.com` по выбранной ноде.
4. Нажмите кнопку питания ещё раз для остановки. Xray слушает HTTP CONNECT на `127.0.0.1:10809` и SOCKS5 на `127.0.0.1:10808`. Системные параметры на первом этапе остаются под управлением пользователя. Профиль хранится в приватном каталоге приложения. Удалите копию из `Download`, если она больше не нужна.

В aShell You выполните команду в сессии часов. В терминале ПК добавьте префикс `adb shell`, передав всю команду одним аргументом. Команда передаёт файл без вывода его содержимого. Значение проверяется после нажатия «Импорт профиля». Ошибка чтения или разбора входящего файла оставляет прежний профиль.

```sh
run-as io.github.xraywatch.app sh -c 'mkdir -p files && umask 077 && cat > files/incoming-profile.part && mv files/incoming-profile.part files/incoming-profile.txt' < /sdcard/Download/profile.txt
```

## Собрать debug APK

Нужны JDK 21, Android SDK Platform 37.1 и Build Tools 37.0.0. Gradle 9.9.2 скачивается wrapper-скриптом с проверкой SHA-256. NDK для модуля Watch не нужен: используется проверенный AAR.

```sh
bash tools/fetch-watch-aar.sh
cd V2rayNG
./gradlew :watch:testDebugUnitTest :watch:lintDebug :watch:assembleDebug
```

В Windows выполните `fetch-watch-aar.sh` через Git Bash, затем используйте `gradlew.bat`. APK появляется в `V2rayNG/watch/build/outputs/apk/debug/watch-debug.apk`. Workflow **Xray Watch ARMv7** прикладывает проверенный debug APK и SHA-256 к запуску CI.

[Аудит](docs/UPSTREAM_AUDIT.md) · [Архитектура](docs/ARCHITECTURE.md) · [Интерфейс](docs/UI_SPEC.md) · [ADB](docs/ADB_RECOVERY.md) · [Проверки](docs/TEST_REPORT.md)

Исходники форка распространяются по GPL-3.0. Лицензия AndroidLibXrayLite — LGPL-3.0, Xray-core — MPL-2.0. Ссылки на закреплённые версии и лицензии указаны в аудите.

[Исходный README v2rayNG](README_UPSTREAM.md)
