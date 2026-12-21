# Hamikus TimeGuard (Belgee X70 / ECARX IHU733P Android 9)

Лёгкий фоновый сторож системной даты (`~17 КБ`) для штатного ГУ **Belgee X70** (`LG IHU733P`, Android 9 / API 28) с установленным `FreeTUGA v5`.

## Зачем нужен
На части автомобилей Belgee X70 часы в контроллере приборной панели (`MCU`, свойства `0x287000ab` / `0x287000aa`) живут в **2016 году** и раз в минуту сбрасывают системную дату Android через `TIME_SET`, из-за чего отваливаются сертификаты HTTPS/TLS в навигаторах и магазинах приложений.

`Hamikus TimeGuard` ловит откат даты (`TIME_SET` / `TIME_TICK` / появление сети) и за `~0.2-0.3 с` переключает `Settings.Global.AUTO_TIME` (`0 -> 1`), возвращая актуальный год из системного NTP-кэша или с `ntp1.vniiftri.ru`.

## Особенности и безопасность
- **Без root** и без модификации `/system`, не пишет в CAN/MCU приборки.
- **Нет разрешения `INTERNET`**: приложение физически не может открывать сетевые сокеты (запросы NTP делает сам системный `NetworkTimeUpdateService`).
- **Бережёт флеш-память (eMMC) ГУ**: счётчик срабатываний хранится только в RAM (`0` записей на `/data` во время поездок). В подземном паркинге без сети и с пустым NTP-кэшем перестаёт дёргать `SettingsProvider` и ждёт появления интернета (`NetworkCallback`).
- **100% обратимо**: выключается тумблером в окне приложения или полностью удаляется одной командой `adb uninstall ru.hamikus.timeguard`.

## Установка по ADB

> Используйте на свой страх и риск. Для установки сторонних APK в `FreeTUGA v5` должен быть активен штатный патчер `ru.freetuga.installer`.

```bash
adb install -r HamikusTimeGuard.apk
adb shell pm grant ru.hamikus.timeguard android.permission.WRITE_SECURE_SETTINGS
adb shell dumpsys deviceidle whitelist +ru.hamikus.timeguard
adb shell am start -n ru.hamikus.timeguard/.MainActivity
```

*(Четвёртая команда — или разовый запуск иконки на экране ГУ — обязательна, чтобы снять системный флаг `FLAG_STOPPED` и активировать автозапуск после перезагрузки автомобиля.)*

## Удаление
```bash
adb uninstall ru.hamikus.timeguard
```

## Сборка из исходников
Нужны JDK и Android SDK Command-line Tools (`aapt2`, `d8`, `zipalign`, `apksigner`):
```bash
./build.sh
```

## Готовый APK (v1.0.3, beta)
- Скачать: [Releases → v1.0.3](https://github.com/hamikus/hamikus-timeguard/releases/tag/v1.0.3)
- Файл: `HamikusTimeGuard.apk` (`20 981 Б`)
- `SHA-256`: `8963c63995a709a53d3d58401299735eb1b76140a3c62f83968e37c2bfdfe76b`
- Подпись: сертификат `SHA-256: 3b6d697e74fb99afaa0e77dd3113a753b333991f257932e6c6aa059f0ebe6a95`
