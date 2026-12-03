# PillLog — напоминания о лекарствах и учёт приёма офлайн

![PillLog — Your medication. Your data.](docs/screenshots/social-preview.png)

<p align="center">
  <a href="https://github.com/inchigor/PillLog/releases/latest"><img src="https://img.shields.io/github/v/release/inchigor/PillLog?label=release&amp;color=40654e" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-40654e" alt="Android 8.0 and newer">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-40654e" alt="GPL-3.0-only license"></a>
  <img src="https://img.shields.io/badge/privacy-offline-40654e" alt="Offline">
  <br>
  <a href="https://alternativeto.net/software/pilllog/about/?utm_source=badge&amp;utm_medium=referral" target="_blank"><img src="https://alternativeto.net/static/badges/badge-compact-light.svg" alt="PillLog — listed on AlternativeTo" width="171" height="58"></a>
</p>

**Ваши лекарства. Ваши данные.** PillLog помогает настроить напоминания, записывать фактический приём и следить за остатками на Android с заботой о приватности.

[English](README.md) · [Сборка и установка](docs/build.md) · [Приватность](PRIVACY.md) · [История изменений](CHANGELOG.md)

<p align="center">
  <a href="https://github.com/inchigor/PillLog/releases/latest"><img src="https://img.shields.io/badge/Download_APK-latest_release-40654e?style=for-the-badge" alt="Download APK — latest release"></a>
</p>

Бесплатное приложение с открытым исходным кодом: без рекламы, аккаунтов, подписок и платных функций.

## Возможности

- **Не забывайте о приёме:** настраивайте повторяющиеся напоминания и ограниченные курсы, откладывайте групповые уведомления, выбирайте повторы и звук. Расписание можно поставить на паузу.
- **Ведите точный журнал:** подтверждайте отдельные или сгруппированные приёмы, отменяйте ошибки и явно отмечайте пропуск. Приём без отметки автоматически пропуском не считается.
- **Следите за запасом:** учитывайте дробные остатки и включайте уведомления о низком запасе; ненужные в списке лекарства можно архивировать.
- **Просматривайте и сохраняйте историю:** доступны карточки за семь дней, подробный журнал и экспорт выбранных лекарств и дат в PDF или CSV.
- **Контролируйте свои данные:** приложению не требуется разрешение INTERNET, в нём нет трекеров и аналитики. Ваши данные хранятся на устройстве. Работайте офлайн, экспортируйте и восстанавливайте локальные копии или включите зашифрованное копирование ежедневно или еженедельно в выбранную локальную папку.
- **Настройте внешний вид:** выбирайте для лекарств одну из 11 форм иконок и 24 цветов. Доступны светлая и тёмная темы. Пользуйтесь приложением на русском или английском языке.

## Скриншоты

Все снимки сделаны с вымышленными данными.

| Сегодня | История | Лекарства | Внешний вид |
| --- | --- | --- | --- |
| <img src="docs/screenshots/showcase-today-light.png" alt="Сегодня" width="180"> | <img src="docs/screenshots/showcase-history-dark.png" alt="История" width="180"> | <img src="docs/screenshots/showcase-medications-light.png" alt="Лекарства" width="180"> | <img src="docs/screenshots/showcase-appearance-light.png" alt="Внешний вид" width="180"> |

[Все скриншоты](docs/screenshots/README.ru.md)

## Установка и обновления

Скачайте подписанный APK из [GitHub Releases](https://github.com/inchigor/PillLog/releases/latest) и проверьте его по соответствующему файлу SHA-256. Для обновлений добавьте адрес `https://github.com/inchigor/PillLog` в [ObtainX](https://github.com/bikram-agarwal/ObtainX). Подробнее — в [инструкции по установке и проверке подписи](docs/build.md#installing-and-updating).

## Частые вопросы

**PillLog работает офлайн?**

Да. Приложению не требуется разрешение INTERNET, в нём нет трекеров и аналитики. Данные хранятся на устройстве, пока вы сами их не экспортируете; аккаунт не нужен.

**PillLog бесплатен и открыт?**

Да. Все функции бесплатны, без рекламы и подписок. Исходный код доступен под лицензией GPL-3.0-only.

**Какие версии Android поддерживаются?**

Android 8.0 и новее.

**Почему напоминание может не появиться или не прозвучать?**

Доставка, звук и показ на экране блокировки зависят от настроек Android. Проверьте диагностику напоминаний в приложении и настройки устройства.

**Можно перенести данные на другое устройство?**

Да. Экспортируйте локальную резервную копию и восстановите её на другом устройстве. Также можно включить зашифрованное копирование по расписанию в выбранную локальную папку.

**PillLog рекомендует лекарства или дозировки?**

Нет. Приложение сохраняет введённые вами данные; справочника лекарств и рекомендаций по лечению или дозировкам в нём нет.

На Android 13 и новее язык выбирается через **Настройки → Язык приложения**. На Android 8–12 используется язык системы.

## Исходный код и лицензия

Собрать приложение можно по [инструкции Gradle](docs/build.md). PillLog распространяется под [GPL-3.0-only](LICENSE). У библиотек остаются свои [лицензии и уведомления](licenses/NOTICE.md). Для сообщений об уязвимостях используйте приватный канал, описанный в [SECURITY.md](SECURITY.md).
