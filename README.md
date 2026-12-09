<div align="center">

<img src="assets/freezgram-icon-black.png" width="128" alt="Freezgram">

# Freezgram

Telegram-клиент для Android с интерфейсом Freezgram, настройками оформления,
Liquid Glass и поддержкой Python-плагинов.

[Анонсы](https://t.me/freezgram) · [Исходники](https://github.com/cneqq/freezgram/tree/freezgram) · [Тестовые APK](https://github.com/cneqq/freezgram/actions/workflows/personal-apk.yml?query=branch%3Afreezgram) · [Старая сборка без плагинов](https://github.com/cneqq/freezgram/releases/tag/personal-115)

</div>

## О проекте

**Freezgram** — независимый Android-клиент на основе [exteraless](https://github.com/exteraless/exteraless)
и [NagramX](https://github.com/risin42/NagramX). Проект развивает собственное оформление
и настройки. Freezgram не является официальным приложением Telegram.

## Возможности

- Собственные название, иконки и оформление Freezgram.
- Настройки Liquid Glass для навигации, шапки чата и панели ввода.
- Настраиваемая iOS-панель навигации и панель ввода.
- Python-плагины с экраном установки, запрашиваемыми разрешениями и журналом событий.
- Настройки оформления, чатов, AyuMoments и функции exteraless/NagramX.
- Русский язык при первом запуске и переводы интерфейса.

Плагины могут выполнять код внутри приложения. Перед установкой проверяйте источник,
запрошенные разрешения и действия плагина. Модель разрешений ограничивает доступ к
поддерживаемым API, но сама по себе не делает неизвестный плагин безопасным.

Настройки Liquid Glass зависят от возможностей Android и устройства; если размытие
или преломление недоступно, интерфейс использует запасную подложку.

## Скачать APK

- **Анонсы обновлений:** [канал Freezgram](https://t.me/freezgram).
- **Тестовые APK с поддержкой плагинов:** откройте [сборки ветки `freezgram`](https://github.com/cneqq/freezgram/actions/workflows/personal-apk.yml?query=branch%3Afreezgram), выберите последний успешный запуск и скачайте APK из раздела **Artifacts**. Для скачивания войдите в GitHub. Артефакты хранятся 3 дня.
- **Старая сборка без плагинов:** [Freezgram №115](https://github.com/cneqq/freezgram/releases/tag/personal-115) из ветки `no-plugins`.

Универсальный APK подходит для ARM64 и x86_64.
Сборки предназначены для **Android 7.0+**. Имя пакета — **`com.freezgram.app`**;
обновление установленного приложения требует того же ключа подписи и более высокого
кода версии.

## Собрать самостоятельно

Клонируйте проект вместе с подмодулями:

```bash
git clone --branch freezgram --recursive --shallow-submodules https://github.com/cneqq/freezgram.git
cd freezgram
```

Для Android-сборки нужны Java 21, Android SDK 37.0, Build Tools 36.0.0,
NDK 27.2.12479018 и CMake 3.31.6. Python runtime плагинов использует Chaquopy/Python 3.11;
для полной локальной сборки также нужны Python 3.11 и bash.

Подробности настройки API, подписи и GitHub Actions: [инструкция по личной сборке](docs/PERSONAL_BUILD.md).

## Ссылки

- Канал Freezgram: [@freezgram](https://t.me/freezgram).
- Репозиторий: [cneqq/freezgram](https://github.com/cneqq/freezgram).
- Исходный проект: [exteraless](https://github.com/exteraless/exteraless).
- База проекта: [NagramX](https://github.com/risin42/NagramX).

Благодарим авторов Telegram, exteraless, NagramX и других проектов,
чей код и материалы используются в клиенте. Авторство унаследованного кода
и материалов сохраняется за их авторами.

## Лицензия

Исходный код распространяется на условиях [GNU GPL v3](LICENSE).
Сведения об отдельных сторонних компонентах находятся в их каталогах.
