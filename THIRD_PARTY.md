# Сторонние библиотеки и ресурсы

В проекте **OldMax** используются следующие внешние компоненты, нативные библиотеки и ресурсы:

| Компонент | Версия | Назначение | Расположение | Лицензия |
| :--- | :--- | :--- | :--- | :--- |
| **Bouncy Castle** (`bcprov`, `bcutil`, `bctls`) | 1.80 | Криптография и поддержка TLS 1.3 на старых Android | `libs/` | MIT-style (Bouncy Castle License) |
| **ZXing Core** | 3.3.3 | Генерация и работа с QR-кодами для входа | `libs/` | Apache License 2.0 |
| **libopus**    | 1.5.2 | Кодирование и декодирование голосовых сообщений (NDK) | нативная сборка | BSD 3-Clause |
| **Twemoji**    | — | Набор графических смайликов | `assets/emoji.zip` | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) · [Twemoji](https://github.com/jdecked/twemoji) |
| **Корневые сертификаты** | — | Доверенные центры сертификации (Russian Trusted Root CA, ISRG Root X1 и др.) | `assets/` | Публичные корневые сертификаты |

## libwebp
Декодер WebP 1.4.0 от Google взят из [Lovit-iOS](https://github.com/Computershik73/Lovit-iOS/tree/3ce2f06/third_party/libwebp). Исходники и лицензия находятся в `native/webp/libwebp`, копия лицензии входит в APK. Для сборки `liboldwebp.so` с нуля используется NDK r16b и `native/webp/Android.mk`.

## Код OldMax
Модули протокола MAX (`MaxPacket`), сериализация **MessagePack**, распаковка **LZ4** и работа с контейнером **Ogg/Opus** (`OggOpus`) реализованы в OldMax на Java. Для работы с Opus используется нативная библиотека.

## Вдохновение и архитектура
Решения по протоколу, опкодам и работе с API MAX адаптированы на основе открытых клиентов **[Lovit-iOS](https://github.com/Computershik73/Lovit-iOS)** (© 2026 Computershik) и **Komet**, распространяемых под лицензией **GNU GPL-3.0**.

Формат запросов управления участниками сверялся с [MAX CLI](https://github.com/WireCatLabs/max-cli). Сведения об авторах и лицензиях приведены в [NOTICE](NOTICE), тексты лицензий — в [LICENSES](LICENSES/).

### Кружки

FFmpeg 5.1.7 (https://ffmpeg.org/releases/ffmpeg-5.1.7.tar.xz) и x264 (https://code.videolan.org/videolan/x264/-/archive/stable/x264-stable.tar.gz), GPL-2.0-or-later. Исходные архивы и изменения для Android в native/circle/build.sh и соседних архивах. Запустить bash build.sh из native/circle перед первой сборкой APK. Требуются Git Bash, MSYS make, Android NDK r16b. Сеть и внешние протоколы FFmpeg отключены. Конвертер собран с платформой android-14 под ARMv5TE, запуск на API 9 не подтверждён.
