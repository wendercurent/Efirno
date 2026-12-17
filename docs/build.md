# Сборка «Эфирно»

[← На главную](../README.md)

Нужны JDK 17, Android SDK Platform 36 и Build Tools 36.1.0. В PowerShell укажите JAVA_HOME и ANDROID_HOME. Для Linux и macOS используйте `./gradlew` вместо `.\gradlew.bat`. Для запуска тестов и сборки APK ключ разработчика не нужен.

## Тесты и сборка

~~~powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
~~~

- `app/build/outputs/apk/debug/app-debug.apk` подписан отладочным ключом.
- `app/build/outputs/apk/release/app-release-unsigned.apk` оптимизирован R8. Перед установкой его нужно подписать.

## Подпись своей сборки

В PowerShell запустите `.\tools\sign.ps1`. При первом запуске скрипт создаст локальный ключ. При последующих запусках он использует тот же ключ. Скрипт записывает `Efirno.apk` в корень проекта, проверяет подпись и показывает SHA-256.

Для публикации используйте чистую копию репозитория. Локальный файл `app/src/main/assets/local-guide.bin`, если он есть, попадает в APK при сборке, даже когда его игнорирует Git.

**Сохраните приватную резервную копию папки `.tools/signing`** для последующих обновлений. Не публикуйте её. Подпись тестовой сборки отличается от релизной.

## Обновление встроенного каталога

Для обычной сборки повторная загрузка справочников не требуется. Чтобы заменить стартовые данные, выполните команды ниже с Python 3.10+ и доступом к интернету.

~~~powershell
python tools/fetch.py
$env:VOLNA_GENERATE='1'
.\gradlew.bat :app:testDebugUnitTest --tests tv.volna.live.SnapshotTest.generate --rerun-tasks
Remove-Item Env:VOLNA_GENERATE
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
~~~

При необходимости команда `python tools/bundle_logos.py` загружает недостающие PNG из начального набора через curl. Обработчик в Importer.kt одинаков для формирования стартового каталога и обновлений на Android. В `app/src/main/assets/catalog.bin` лежат сжатые данные, в `app/src/main/assets/geo.tsv` — справочник территорий. Генератор исключает из стартового каталога ссылки с признаками временной авторизации и идентификаторами устройств. При обновлении на устройстве используются актуальные ссылки источников.

В локальный APK можно включить начальный кэш своей телепрограммы. Сохраните полученный файл rucis.xml.gz в .tools/feeds/today.xmltv.gz и задайте EFIRNO_LOCAL_GUIDE=1 на время генерации. В приложение попадут только сопоставленные названия передач и время для открытых каналов. Устаревшие записи игнорируются. Этот временный файл local-guide.bin исключён из Git и архива исходников. Сборка без него загружает телепрограмму по сети.

## GitHub Actions

В [.github/workflows/android.yml](../.github/workflows/android.yml) настроены сборки для ветки main, pull request и ручного запуска. В Actions выберите **Efirno APK → Run workflow**. Параметр refresh обновляет каталог только в этой сборке. Артефакт Efirno-Android содержит тестовый APK, неподписанный релизный APK и отчёт о тестах. Для локальной установки готового релиза используйте подписанный Efirno.apk. Ключ подписи на GitHub не передаётся.
