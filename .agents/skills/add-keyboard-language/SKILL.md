---
name: add-keyboard-language
description: Steps for adding a new language layout to Deck Keyboard. Use when adding or modifying a language, script, or input method in keyboard/.
---

# Add a keyboard language

Do every step in order; each ends with a check. Read [principles](../deck-design/guides/principles.md) and [gamepad](../deck-design/guides/input/gamepad.md) first.

## 1. Design the 11 × 4 character grid

Deck Keyboard uses a fixed 13 × 5 ortholinear grid; the character area is **4 rows of exactly 11 characters** (`Grid.CHAR_ROWS = 4`, `Grid.CHAR_COLS = 11`). Every row string must have length 11, or `charAt` will throw `IndexOutOfBoundsException`.

Decide:
- **Native display name** (e.g. `"Deutsch"`, `"Русский"`, `"हिन्दी"`) and its `java.util.Locale`.
- **Base `rows`**: 4 strings of 11 characters (row 0 is usually `1234567890-`, rows 1–3 are the language's standard layout such as QWERTY, QWERTZ, AZERTY, ЙЦУКЕН, 2-beolsik, or InScript).
- **`shiftedRows`** (optional): only when Shift maps to different characters rather than uppercase (e.g. Korean double consonants, Hindi InScript vowels/aspirated consonants).
- **`emailRows`** (optional): Latin layouts that replace `/` or `:` with `@` and `_` in email fields.
- **`autoCaps` and `supportsShift`**: set `autoCaps = false` for caseless scripts (CJK, Devanagari, Arabic). Set `supportsShift = false` only if Shift has no role at all.
- **`variants`**: language-prioritized long-press / hold-A accent overrides (put the language's most common accented letters first).
- **Composing needed?** Scripts that combine keystrokes into syllables or candidates (like Korean Hangul, Japanese Romaji, Chinese Pinyin) need a `ComposingEngine`. Scripts handled directly by Unicode/HarfBuzz (Latin, Cyrillic, Devanagari) do not.

Done when every row is verified to be 11 characters long and you know whether a `ComposingEngine` is needed.

## 2. Register the layout in `Settings.kt`

In `keyboard/src/main/java/dev/ryly/deck/keyboard/Settings.kt`:

1. Add the enum entry to `KeyboardLayout(val label: String, val locale: Locale? = null)` with its native label and `Locale`.
2. Keep `KbSettings.layouts` default as `listOf(KeyboardLayout.ENGLISH, KeyboardLayout.EMOJI)` — new languages are added via Settings → **Layouts** → **Add layout**.

Done when the new entry appears in `KeyboardLayout` with a valid `Locale`.

## 3. Add the `LanguageSpec` in `Language.kt`

In `keyboard/src/main/java/dev/ryly/deck/keyboard/Language.kt`:

1. Define a `LanguageSpec` with `layout`, `rows`, and any `shiftedRows`, `emailRows`, `autoCaps`, `supportsShift`, and `variants`.
2. Register it in `Languages.ALL`.

Done when `Languages.of(KeyboardLayout.<NEW>)` returns your spec and every string in `rows`, `shiftedRows`, and `emailRows` has length 11.

## 4. Add a `ComposingEngine` (only if the language composes inline)

Skip this step for direct-character layouts (Latin, Cyrillic, Devanagari, etc.).

1. Implement `ComposingEngine` in `keyboard/src/main/java/dev/ryly/deck/keyboard/ComposingEngine.kt`:
   - `composing`: current inline underlined text.
   - `localCandidates`: algorithmic candidates (if any, e.g. Hiragana/Katakana).
   - `input(ch, shifted)`: returns newly committed text; updates `composing`.
   - `backspace()`: deletes one step from the composing buffer and returns `true`, or returns `false` when empty.
   - `commit()` and `reset()`.
2. Wire it in `KeyboardState.engineFor(layout)` in `keyboard/src/main/java/dev/ryly/deck/keyboard/KeyboardState.kt`.
3. If the language has no spaces between words (like Japanese/Chinese), add it to `noSpace` in `KeyboardState.pickSuggestion` and to `KeyboardService.pressSpace` so Space commits the top candidate instead of inserting a space.

Done when composing, backspace decomposition, cursor movement, layout switching, and submit all commit or clear cleanly.

## 5. Dictionary and suggestions rule

- **Never bundle a dictionary asset for non-English languages.** Only English uses `assets/words.txt` (and strictly as a fallback when the OS spell checker returns no results).
- All other languages automatically use Android's OS `SpellCheckerSession` for `KeyboardLayout.locale` via `Suggest.kt`. No changes to `Suggest.kt` are needed as long as `KeyboardLayout.locale` is set.

Done when no non-English dictionary assets were added.

## 6. Build and verify

- Run `./gradlew :keyboard:assembleDev`.
- Check that every `rows`, `shiftedRows`, and `emailRows` string is length 11.

Done when `:keyboard:assembleDev` succeeds cleanly.
