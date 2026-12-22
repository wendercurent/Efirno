# Как помочь «Эфирно» · Contributing

[Русский](#русский) · [English](#english)

## Русский

Спасибо, что помогаете улучшить «Эфирно». Я принимаю сообщения и изменения на русском и английском. Пожалуйста, соблюдайте [правила сообщества](CODE_OF_CONDUCT.md).

### Сообщить о проблеме или предложить идею

Сначала проверьте [существующие обращения](https://github.com/wendercurent/Efirno/issues). Если нашли похожее, добавьте свой пример. Иначе [выберите шаблон](https://github.com/wendercurent/Efirno/issues/new/choose). Для уязвимостей есть [закрытый канал](SECURITY.md).

| Что случилось | Что поможет разобраться |
| --- | --- |
| Канал не открывается или прерывается | Название, страна и регион в каталоге, тип сети, примерное время и текст ошибки. Уточните, работают ли другие каналы. |
| В программе неверная передача | Канал, дата, местное время, часовой пояс, показанное и ожидаемое название. |
| Пульт теряет фокус | Экран, начальная кнопка, последовательность нажатий и место, куда попало выделение. |
| Интерфейс мешает пользоваться приложением | [Опишите препятствие](ACCESSIBILITY.md). Достаточно текста, скриншот необязателен. |
| Хочется новую функцию | Опишите задачу и приведите пример, как вы решили бы её на телевизоре или телефоне. |

Не публикуйте PIN, личные данные, закрытые списки каналов или адреса потоков с ключами. Если неверна возрастная маркировка, укажите канал и регион без кадров эфира.

### Подготовить изменение

1. Создайте форк, клонируйте его и создайте ветку от актуальной **main**. Для крупного изменения удобно заранее обсудить идею в Issues.
2. Подготовьте JDK 17, Android SDK Platform 36 и Build Tools 36.1.0. Встроенный каталог уже в репозитории. Для отладки не нужны его повторная генерация и ключ выпуска.
3. Сохраните поддержку Android 6.0 и новее. Для новых надписей используйте `tr(ru, en)`. Проверьте, что текст помещается на обоих языках.
4. Запустите тесты и соберите отладочный APK из корня проекта.

~~~sh
./gradlew testDebugUnitTest assembleDebug
~~~

В Windows используйте `.\gradlew.bat testDebugUnitTest assembleDebug`. Готовый файл находится в `app/build/outputs/apk/debug/app-debug.apk`. Удобнее проверять его на отдельном эмуляторе. [Подробности сборки](docs/build.md).

### Открыть pull request

- Направьте изменения в **wendercurent/Efirno → main**. Опишите задачу, результат и способ проверки. Если исправляете ошибку, по возможности добавьте тест в [набор тестов приложения](app/src/test/java/tv/volna/live).
- Для интерфейса проверьте касания и пульт. Пройдите путь стрелками, нажмите OK и «Назад», проверьте положение фокуса. Укажите, какие устройства или режимы не удалось проверить. Для правок документации достаточно проверить текст и ссылки.
- Не включайте в коммит APK, ключи, локальный кэш телегида или случайно пересобранный каталог. Для сторонних данных, изображений и кода укажите источник и условия использования. Присылайте только то, чем вправе делиться.

## English

Thanks for helping improve Efirno. I welcome reports and contributions in Russian or English. Please follow the [code of conduct](CODE_OF_CONDUCT.md#english).

### Report a problem or suggest a feature

Search [existing issues](https://github.com/wendercurent/Efirno/issues) first. Add your example to a matching report or [choose a template](https://github.com/wendercurent/Efirno/issues/new/choose). Use the [private reporting process](SECURITY.md#english) for vulnerabilities.

| Problem | Helpful details |
| --- | --- |
| Stream fails or stalls | Channel, selected country and region, network type, approximate time, error message and whether other channels play. |
| Incorrect listing | Channel, date, local time, time zone and the displayed and expected titles. |
| Remote loses focus | Screen, starting control, key sequence and where the highlight landed. |
| An interface barrier | [Describe the barrier](ACCESSIBILITY.md#english). A text description is enough. |
| Feature idea | Describe the task and how you would do it on a TV or phone. |

Keep PINs, personal details, private playlists and signed stream URLs out of public posts. For an incorrect age rating, give the channel and region without attaching footage.

### Prepare a change

1. Fork the repository, clone your fork and branch from the latest **main**. For larger changes, consider discussing the idea in Issues first.
2. Install JDK 17, Android SDK Platform 36 and Build Tools 36.1.0. The catalogue is included. A debug build needs neither a catalogue refresh nor a release signing key.
3. Keep Android 6.0 and later working. Use `tr(ru, en)` for new UI text and check that both languages fit.
4. Run the tests and build a debug APK from the project root.

~~~sh
./gradlew testDebugUnitTest assembleDebug
~~~

On Windows run `.\gradlew.bat testDebugUnitTest assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`. A separate emulator is a convenient place to install it. See the [build guide in Russian](docs/build.md).

### Open a pull request

- Target **wendercurent/Efirno → main**. Describe the problem, the result and how you checked it. For a bug fix, add a regression test to the [app tests](app/src/test/java/tv/volna/live) where practical.
- For UI changes, try touch and remote navigation. Use the arrows, OK and Back, and check where focus returns. Mention any devices or modes you could not test. Documentation changes only need a text and link check.
- Exclude APKs, private keys, local listings and unrelated catalogue rebuilds. Credit third-party data, images and code, including their terms. Submit only material you have permission to share.
