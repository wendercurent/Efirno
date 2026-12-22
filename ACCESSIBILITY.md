# Доступность «Эфирно» · Accessibility

[Русский](#русский) · [English](#english)

## Русский

Я стремлюсь сделать так, чтобы выбрать канал, прочитать программу и управлять эфиром можно было как с пульта, так и с сенсорного экрана. Приложение рассчитано на телефоны, планшеты, телевизоры и приставки с Android 6.0 и новее, включая Android TV и Google TV.

### Что можно настроить

- **Пульт.** Стрелки перемещают выделение, OK выбирает действие, «Назад» возвращает на предыдущий экран. В **Настройки → Приложение → Пульт** можно переназначить стрелки для просмотра со скрытой панелью. OK снова покажет кнопки плеера.
- **Субтитры.** В **Настройки → Субтитры → Оформление** можно изменить размер текста от 70 до 200%, шрифт, контраст текста и фона, прозрачность и обводку. Пример меняется сразу.
- **Распознавание речи.** Если в эфире нет текстовой дорожки, в разделе **Настройки → Распознавание речи** можно скачать модель для языка передачи. Подробнее в [руководстве](docs/guide.md#если-у-канала-нет-текста).

### Известные ограничения

Каналы сами определяют, когда передавать субтитры. Для текста, уже встроенного в картинку, размер и оформление изменить нельзя. Распознавание речи может запаздывать и ошибаться. Полная проверка с TalkBack и увеличенным системным шрифтом на разных устройствах ещё не проведена.

### Если что-то мешает пользоваться приложением

**[Сообщить о проблеме доступности](https://github.com/wendercurent/Efirno/issues/new?template=accessibility.md)**. Например, «В телегиде нажимаю вправо три раза, выделение исчезает и я не могу открыть передачу». Можно добавить модель устройства и способ управления. Не нужны скриншоты, медицинские сведения или объяснение, почему вы пользуетесь вспомогательной технологией. Обращение будет публичным.

## English

My goal is to make finding a channel, reading the guide and controlling playback practical with a remote or touch screen. Efirno targets phones, tablets, TVs and set-top boxes running Android 6.0 or later, including Android TV and Google TV.

### Available controls

- **Remote.** Move focus with the arrows, select with OK and return with Back. Under **Settings → App → Remote control**, remap the arrows for playback with the controls hidden. Press OK to bring the player controls back.
- **Captions.** Under **Settings → Subtitles → Appearance**, adjust text size from 70 to 200%, font, text and background colours, opacity and outline. The preview updates immediately.
- **Speech recognition.** When a stream has no text track, download a model for the spoken language under **Settings → Speech recognition**. See [captions and translation](README.en.md#captions-and-translation).

### Known limitations

Broadcasters determine when captions are available. Text embedded in the video cannot be resized or restyled. Speech recognition may lag or make mistakes. Testing across devices with TalkBack and enlarged system fonts is incomplete.

### Report a barrier

**[Open an accessibility issue](https://github.com/wendercurent/Efirno/issues/new?template=accessibility.md)**. A short description is enough. For example, “After I press Right three times in the guide, the highlight disappears and I cannot open the programme.” Device and input details help. Screenshots, medical information and an explanation of why you use assistive technology are unnecessary. Reports are public.
