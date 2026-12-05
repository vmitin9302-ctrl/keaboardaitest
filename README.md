# Keaboard AI

Android-клавиатура (IME) в духе Яндекс.Клавиатуры, но с тремя отличиями:

- локальная LLM на устройстве (генерация, переформулировка, подсказки без сети);
- внешние API по ключу пользователя (OpenRouter, OpenAI-совместимые, Anthropic-совместимые);
- расширенный буфер обмена и голосовой ввод по долгому нажатию на пробел.

Пакет: `io.keaboard.ai`. Репозиторий — общая база: сюда пишется код, отсюда его
можно поднять и прогнать сборку/тесты в любой другой среде.

## Что уже работает

**Этап 1 — каркас**

- IME-сервис на `InputMethodService`, собственная View-клавиатура без XML-иерархии;
- раскладки RU / EN / символы, `Shift`, `Caps Lock`;
- необязательный цифровой ряд над буквами (включается в настройках);
- `Backspace` с удалением выделения, `Enter` через `sendDefaultEditorAction`;
- долгое нажатие на пробел (350 мс) — голосовой ввод через `SpeechRecognizer`;
- история буфера обмена: до 100 записей, панель со вставкой по тапу и удалением по долгому нажатию;
- экран настроек.

**Этап 2 — подсказки и автокоррекция**

- словари RU и EN по 25 000 слов, загружаются из assets в фоновом потоке;
- строка подсказок в верхней панели: до трёх слов по префиксу, тап — вставка;
- автокоррекция при постановке пробела: Дамерау — Левенштейн с лимитом
  (1 для коротких слов, 2 для длинных), при равном расстоянии побеждает частотное слово;
- слова короче трёх букв, капс и слова из личной модели не исправляются;
- личная модель: выученные слова и пары слов хранятся локально (SharedPreferences + JSON);
- предсказание следующего слова на выученных биграммах;
- 20 юнит-тестов на движок (расстояние, словарь, корректор).

Чего пока нет: свайп-ввода, эмодзи/стикеров, тем, переводчика, локальной LLM,
внешних API, composing text. План — в [docs/ROADMAP.md](docs/ROADMAP.md).

## Требования

- JDK 17;
- Android SDK: platform 35, build-tools 35;
- Gradle 8.13 (идёт через wrapper, отдельно ставить не нужно).

## Сборка и тесты

```powershell
$env:JAVA_HOME = "C:\Program Files\Zulu\zulu-17"   # путь к вашему JDK 17
.\gradlew.bat testDebugUnitTest assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## Первый запуск

1. Открыть «Keaboard AI» → «Включить клавиатуру в системе» → включить IME.
2. «Выбрать текущую клавиатуру» → выбрать Keaboard AI.
3. Для голоса: «Разрешить микрофон».
4. Опционально: включить «Цифровой ряд над буквами».

## Структура

```
app/src/main/java/io/keaboard/ai/
  ime/KeyboardImeService.kt      IME-сервис: ввод, подсказки, автокоррекция, голос, клипборд
  ui/KeyboardView.kt             отрисовка клавиатуры, строка подсказок, панель буфера
  ui/KeyboardLayouts.kt          раскладки RU/EN/SYM/цифры
  engine/Lexicon.kt              словарь: бинарный поиск, префиксы, кандидаты по длине
  engine/DamerauLevenshtein.kt   расстояние с ранним выходом по лимиту
  engine/SpellCorrector.kt       подсказки и автокоррекция
  engine/PersonalModel.kt        выученные слова и биграммы
  engine/Dictionaries.kt         загрузка словарей из assets
  clipboard/ClipboardStore.kt    история копирований
  settings/SettingsActivity.kt   настройки
app/src/main/assets/dict/        словари ru.txt, en.txt + NOTICE
app/src/test/java/.../engine/    юнит-тесты движка
```

## Словари

`app/src/main/assets/dict/{ru,en}.txt` — производные от
[FrequencyWords](https://github.com/hermitdave/FrequencyWords) (корпус OpenSubtitles2018),
лицензия содержимого **CC BY-SA 4.0**. Обрезка, фильтрация и формат описаны в
`app/src/main/assets/dict/NOTICE.txt`. При распространении APK атрибуция должна
оставаться в приложении (экран «О программе» добавим на этапе 6).

## Проверка на другой машине

```powershell
.\gradlew.bat testDebugUnitTest    # 20 тестов движка
.\gradlew.bat assembleDebug        # сборка APK
.\gradlew.bat lintDebug            # статический анализ
```

Тестируемая часть — вся логика `engine/`: она не зависит от Android SDK, поэтому
тесты идут на JVM без эмулятора. Всё, что требует `Context`, тестируется
instrumentation-тестами на этапе 6.
