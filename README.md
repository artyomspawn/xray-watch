# Xray Watch 0.1.0

Самостоятельный Wear OS клиент для проверки локального прокси Xray на ARMv7. Основа форка — v2rayNG 2.4.3 и его AndroidLibXrayLite. Пакет часов `io.github.xraywatch.app`, Android API 30 и выше.

## Первый запуск на Galaxy Watch

1. Установите debug APK через `adb install -r XrayWatch_0.1.0_armeabi-v7a.apk` или aShell You. При использовании aShell You перенесите файл в `Download`, скопируйте его в `/data/local/tmp/xraywatch.apk` и выполните `pm install -r /data/local/tmp/xraywatch.apk`.
2. В `Download` поместите UTF-8 файл `profile.txt` с одной вашей ссылкой VLESS Reality TCP. На ПК можно использовать `adb push profile.txt /sdcard/Download/profile.txt`. Ссылка должна содержать `security=reality`, `sni`, `fp` и `pbk`. Клиент принимает UUID, TCP/RAW, пустой `flow` или `xtls-rprx-vision`.
3. Откройте «Импорт профиля», выберите файл, затем нажмите кнопку питания. Успешный запуск показывает «Локальный прокси готов» и время запроса HTTPS через `gstatic.com` по выбранной ноде.
4. Нажмите кнопку питания ещё раз для остановки. Xray слушает HTTP CONNECT на `127.0.0.1:10809` и SOCKS5 на `127.0.0.1:10808`. Системные параметры на первом этапе остаются под управлением пользователя. Профиль хранится в приватном каталоге приложения. Удалите копию из `Download`, если она больше не нужна.

Если на часах недоступен системный выбор файла, для первой установки debug APK можно передать профиль прямо в его приватный каталог из CMD или POSIX shell. Выполняйте импорт до открытия приложения. Команда заменяет сохранённый профиль.

```sh
adb shell -T "run-as io.github.xraywatch.app sh -c 'mkdir -p files && umask 077 && cat > files/profile.new && mv files/profile.new files/profile.txt'" < profile.txt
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
