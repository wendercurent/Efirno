# Безопасность «Эфирно» · Security policy

[Русский](#русский) · [English](#english)

## Русский

**[Сообщить об уязвимости конфиденциально](https://github.com/wendercurent/Efirno/security/advisories/new)** через GitHub. Войдите в свою учётную запись и выберите **Security → Advisories → Report a vulnerability**. Не открывайте публичный issue или pull request с подробностями уязвимости.

### Что прислать

- Версию и номер сборки из **Настройки → Об Эфирно**, версию Android и источник установки. Для своей сборки укажите коммит.
- Что затронуто и чем это грозит пользователю. Например, приложение раскрыло закрытый адрес плейлиста или автоматически приняло неподписанное обновление каталога.
- Минимальные шаги на собственном устройстве, ожидаемое и фактическое поведение. Замените реальные данные вымышленными. Не прикладывайте ключи подписи, токены, PIN, личные плейлисты или полные журналы.

Если Android предупреждает об угрозе, остановите установку. Укажите точный текст предупреждения, имя APK и, если доступна, сумму SHA-256. Оставьте Play Protect включённым.

### Версии и исправления

Я поддерживаю [последний стабильный выпуск](https://github.com/wendercurent/Efirno/releases/latest) и принимаю сообщения о проблемах в ветке **main**. Исправления выходят в новых версиях. Для старых, отозванных и предварительных сборок отдельные обновления не предусмотрены. Если проблема обнаружилась в старой версии, сообщить о ней всё равно можно.

Я проверю сообщение, при необходимости запрошу подробности в закрытой переписке GitHub и согласую с вами раскрытие подтверждённой проблемы. Пожалуйста, дождитесь исправления или согласованной даты, прежде чем публиковать технические детали.

Сбои воспроизведения, пропуски в телепрограмме и обычные ошибки интерфейса можно [обсудить публично](https://github.com/wendercurent/Efirno/issues/new/choose), если сообщение не содержит конфиденциальных данных.

## English

**[Report a vulnerability privately](https://github.com/wendercurent/Efirno/security/advisories/new)** on GitHub. Sign in and go to **Security → Advisories → Report a vulnerability**. Keep vulnerability details out of public issues and pull requests.

### What to include

- Version and build under **Settings → About Efirno**, Android version and installation source. For a custom build, include the commit.
- The affected feature and impact. For example, the app may have disclosed a private playlist URL or automatically accepted an unsigned catalogue update.
- Minimal steps on your own device, expected behaviour and actual results. Use synthetic data. Omit signing keys, tokens, PINs, personal playlists and full logs.

If Android warns that the app could be harmful, stop the installation. Include the exact warning, APK filename and SHA-256 digest if available. Keep Play Protect enabled.

### Support and disclosure

I support the [latest stable release](https://github.com/wendercurent/Efirno/releases/latest) and accept reports against **main**. Fixes ship in new releases. Older, withdrawn and pre-release builds do not receive separate patches. Reports about issues first observed in older versions are still welcome.

I will review the report, follow up privately on GitHub if needed and coordinate disclosure of confirmed issues with you. Please wait for a fix or an agreed disclosure date before sharing technical details.

For playback failures, missing listings or ordinary interface bugs, [open a public issue](https://github.com/wendercurent/Efirno/issues/new/choose) after removing sensitive information.
