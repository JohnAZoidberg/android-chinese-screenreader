# DianDu 點讀

An open-source Android **tap-to-define screen reader for Chinese**, inspired by
[Pleco](https://www.pleco.com/)'s Screen Reader feature.

A floating 讀 button hovers over your other apps. Tap it to enter **reading
mode**: tap any Chinese character on screen and DianDu highlights the word it
belongs to and shows its pronunciation (tone-colored) and definitions in English, German, or both.
The arrow buttons (◀ and ▶) move word by word. Use ⊖ or ⊕ to remove or add
one character at the right edge of the selection. ▶ starts a new lookup
immediately after the highlight. If you shorten 桌子 to 桌, ▶ starts at 子.

By default DianDu shows **traditional characters (繁體)** and **zhuyin
(ㄅㄆㄇ 注音)** — Taiwan conventions. Both are switchable to simplified and/or
pinyin in the app's settings screen.

<p align="center">
  <img src="screenshots/reading-mode.png" width="280"
       alt="Reading mode on DianDu's own settings screen: 繁體 is selected and the panel shows its zhuyin (ㄈㄢˊ ㄊㄧˇ) and English definition">
</p>

Everything runs **on-device**: screen text is read through Android's
accessibility APIs (no OCR, no screenshots) and is never stored or transmitted.

## How it works

- A `ReaderService` (an [`AccessibilityService`](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService))
  draws the floating button and the reading-mode overlay using
  `TYPE_ACCESSIBILITY_OVERLAY` windows — no "draw over other apps" permission needed.
- On entering reading mode, it walks the accessibility node tree of the visible
  windows and asks each text node for **per-character screen rectangles** via
  [`EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY`](https://developer.android.com/reference/android/view/accessibility/AccessibilityNodeInfo#EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)
  (API 26+). This is how a tap maps to an exact character without OCR.
- The tapped character is expanded to a word by longest-match segmentation
  against **[CC-CEDICT](https://cc-cedict.org/)** (124k+ English entries) and/or
  **[HanDeDict](https://handedict.zydeo.net/)** (160k+ German entries),
  selectable in settings. Both are bundled gzipped; each is built into its
  own SQLite database the first time that language is enabled. English
  stands alone; German mode keeps English open as a fallback for words
  HanDeDict doesn't cover.
- CC-CEDICT's numbered pinyin is converted on the fly to zhuyin (ㄊㄞˊ ㄨㄢ)
  or diacritic pinyin (Tái wān), colored by tone
  (1 red, 2 green, 3 blue, 4 purple, 5 gray).

## Dictionary

In settings, choose **Definitions → Both** to see **EN** and **DE** entries
together in the dictionary and reading overlay. Each dictionary lists its own
pronunciations and meanings. If only one has the word, you’ll see just that
language. Search previews favor English when both sources match. English is
the default. Choose **Deutsch** for German with English fallback.

Open DianDu to search the bundled offline dictionary without enabling the
screen reader. Type or paste traditional or simplified Chinese, or search
by pinyin. Exact headwords appear before words that start with your query.
In **Deutsch** or **Both**, enter a German word of at least two letters, such as `Wasser`, `Hund`, or
`schön` to find Chinese translations. Search matches whole words in German
meanings, skips usage examples, ignores case, and treats ß and ss alike.
Use umlauts where applicable. Exact pinyin matches come first, then German
matches, then pinyin prefixes. The first time you enable German after this
update, DianDu rebuilds the German dictionary and its search index offline.

Headwords in search results, recent lookups, the entry header, and CHARS
are colored by tone, one color per character, using the same colors as the
reader (the first listed pronunciation decides when a word has several).
Results show pronunciation and a definition preview. Paste a Chinese
sentence into the same field to see its words in order when the text is not
a headword or prefix. Each word groups its dictionary pronunciations, with
short glosses and ordinary meanings ahead of entries that only list a surname
or variant form. Tap a word to see its full definitions. Punctuation,
spaces, and non-Chinese text are skipped. Word boundaries are estimated
from the dictionary, so some splits may be imperfect.

Clear the search field to see your recent lookups. DianDu keeps up to 100
entries on this device, newest first, shown like search results with
pronunciation and a definition preview. Tap a word to reopen it, or use
**Clear history** to remove the list. History includes entries opened from
search, CHARS, or the reader's **Open in dictionary** action. It does not
record typed queries or words previewed in the reader overlay.

Tap a result to open its entry. From any tab, tap the large word at the top
to copy it to the clipboard as plain text.

- **DICT** shows pronunciations and full definitions.
- **CHARS** lists the individual characters in word order. Tap one to open
  its own dictionary entry. Back returns to the original word's CHARS tab.
- **GLYPHS** displays each character as large as the screen allows in the
  handwritten-style Iansui font, with Android's font as a fallback. Each
  character fills its own page: swipe up or down to snap to the next or
  previous character. Tap **Play strokes** to see each stroke drawn in order,
  with a brief pause between strokes.
  Follow the moving green dot for direction and the counter for your place.
  Tap **Stop** to return to the font early, or **Play strokes** again after
  playback ends to repeat. The offline animation reveals calligraphic stroke outlines
  along their centerlines. Shapes and stroke order may differ from the font or regional writing conventions. The button
  appears only for the 9,574 characters with stroke data.
- **台語** looks up the word in Taiwanese and offers optional audio.
- **WRITE** keeps the word small above a square practice grid. Draw with
  your finger or stylus. Turn on **Trace** to show a faint Iansui character
  behind your strokes. For longer words, swipe up outside the grid to
  move to the next character or down to go back. You can also pick a
  character from the dropdown. Changing characters clears the drawing,
  even with Trace off. Toggling Trace keeps your ink.
  Tap **Undo** to remove the last stroke or **Clear**
  to start again. Writing is freehand and ungraded. It stays while you
  switch tabs but is lost when you leave the entry or rotate the device.

Tap a tab or swipe horizontally below the tabs to switch views. On WRITE,
swipes inside the grid draw strokes. Tap GLYPHS to check the reference
and WRITE to return to your drawing. Each scrolling tab keeps its position.

The dictionary follows your script, pronunciation, and definition-language
settings. Open settings from the dictionary screen, or tap **Open in
dictionary** in the reader overlay to look up the selected word directly.
The floating reader button stays out of the way while the dictionary is open.

### Taiwanese (台語)

Type a traditional Chinese word or phrase and tap **Look up in 台語** to
search the entire query, including phrases the Mandarin dictionary would
split. For example, try **你在做什麼？** From reading mode, use **Open in
dictionary** and select **台語**.

The bundled text (~2 MB compressed) works offline. Results show Taiwanese
characters, Tâi-lô and Mandarin definitions or example translations.
The app shows up to 12 word matches and 12 examples. Word matches include
regional equivalents, matching headwords and matches in Mandarin definitions.
Check the meaning in context. A definition containing your query can describe
a different expression. Results use the dictionary's headword readings and
do not list every regional pronunciation. There is no automatic sentence
translation or simplified-to-traditional conversion in this search.

For optional offline word audio, open **Word recordings** in the 台語 results.

1. Tap **Download page** to open the [Ministry of Education downloads](https://sutian.moe.edu.tw/zh-hant/siongkuantsuguan/)
   in your browser. Download **詞條音檔mp3** (`sutiau-mp3.zip`) and leave it zipped.
2. Return to **Word recordings → Import ZIP** and select the file.
   Allow about 292 MB for the private copy in addition to the download.
   After import succeeds you can delete the downloaded file.
3. Tap **Listen** on a word with a recording. Example sentences are text only.
   Use **Word recordings → Remove** to free the app's copy.

DianDu requests no internet or broad storage permission. The browser link
opens the same download page for every query. Import checks the expected
recording names and sizes against the bundled dictionary. A different edition
may be incompatible.

## Screen reader usage

1. Install via Obtainium or build locally (below). The dictionary builds on first use (~a few seconds).
2. Enable **DianDu screen reader** in *Settings → Accessibility*.
3. A floating 讀 button appears; drag it wherever you like.
4. Tap it → it becomes a draggable ✕ and every Chinese character on screen
   is tappable → read. ◀ ▶ step word by word, ⊖ ⊕ shrink/grow the selection
   one character at a time, ✕ exits reading mode. Tapping the large word in
   the panel copies it to the clipboard. The panel docks at the bottom and
   automatically moves to the top when it would cover the selected word. If the screen changes
   underneath, DianDu re-scans automatically (can be disabled in settings).

## Phone installs and updates

Once a signed release is available, add
https://github.com/JohnAZoidberg/android-chinese-screenreader to Obtainium
as a GitHub source and install `diandu.apk` through it. Enable update checks
and approve Android installation prompts as needed. DianDu has no built-in updater.

Older debug builds used the release ID `app.diandu` with a different signature.
If Android rejects the update, save any needed data before uninstalling the old
build. Uninstalling clears local data. Install the signed release and re-enable
the accessibility service.

## Building and testing

Use Android SDK platform 35 and JDK 17. With an emulator running, use its
serial from `adb devices` in place of the example below.

```sh
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest
make flash SERIAL=emulator-5554
```

This installs and launches DianDu Dev (`app.diandu.debug`), which can coexist
with the release. Enable accessibility separately for the debug app.
Omitting SERIAL lets adb choose the device, which may be your phone.

## Publishing releases

Branches and pull requests build debug artifacts. A new `vMAJOR.MINOR.PATCH`
tag triggers release tests, APK signing and verification, and a GitHub Release.
Use a higher version than the last release. For example, after pushing the
tested commit, run `git tag v0.2.0` and `git push public v0.2.0` if unused.
Gradle takes the tag without v as `releaseVersion` (local default 0.1.0).
The version code is major × 1,000,000 + minor × 1,000 + patch + 1.
Use decimal components without leading zeros, major up to 2099 and minor
and patch up to 999.

DianDu and Blading Tag share the original single-key PKCS12 keystore
`~/blading-tag.p12`. Back up the file and password securely. Access to either
repository's signing secrets can compromise both apps. Restrict workflow and
tag changes to trusted maintainers. Each repo stores its own Actions secrets.
To restore DianDu's secrets, run the following locally and enter the existing
password at the hidden prompt. Never commit the key or paste passwords into chat.

```sh
base64 -w0 ~/blading-tag.p12 | gh secret set ANDROID_KEYSTORE_BASE64 --repo JohnAZoidberg/android-chinese-screenreader
gh secret set ANDROID_KEYSTORE_PASSWORD --repo JohnAZoidberg/android-chinese-screenreader
```

## Limitations / roadmap

- Works wherever apps expose real text through the accessibility framework
  (native views, Jetpack Compose, and modern WebViews do). Text drawn as
  pixels — images, video subtitles, some games — would need an OCR fallback
  (e.g. ML Kit Chinese text recognition); planned as a future mode.
- While reading mode is active the overlay intercepts touches, so you can't
  scroll the app underneath (same as Pleco); exit, scroll, re-enter. Content
  that changes by itself is picked up automatically by the auto-rescan.
- Word segmentation is greedy longest-match against the dictionary, which is
  occasionally wrong at word boundaries.
- No flashcards yet.

## License

- App code: [MIT](LICENSE).
- Glyph font: [Iansui](https://github.com/ButTaiwan/iansui), © The Iansui
  Project Authors, bundled under the [SIL Open Font License 1.1](app/src/main/assets/licenses/Iansui-OFL.txt).
- Stroke paths in `strokes.bin` are adapted from [Make Me a Hanzi](https://github.com/skishore/makemeahanzi)
  `graphics.txt` (Arphic PL KaitiM GB and UKai), under the
  [Arphic Public License](app/src/main/assets/licenses/Arphic-english.txt).
  Rebuild with `python3 tools/pack_strokes.py graphics.txt` (Python 3.10+).
- Dictionary data:
  - [教育部《臺灣台語常用詞辭典》](https://sutian.moe.edu.tw/zh-hant/),
    © Ministry of Education, Taiwan. Text and optional recordings under
    [CC BY-ND 3.0 TW](https://creativecommons.org/licenses/by-nd/3.0/tw/)
    ([source notice](https://sutian.moe.edu.tw/zh-hant/piantsip/pankhuan-singbing/)).
    Repack selected fields into gzip-compressed `taigi.dat` with `python3 tools/pack_taigi.py kautian.ods`.
    Set `TAIGI_ZIP` to the absolute path of the official word MP3 ZIP when
    running `./gradlew testDebugUnitTest --rerun-tasks` to exercise import.
  - [CC-CEDICT](https://cc-cedict.org/), © CC-CEDICT contributors, licensed
    [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) (bundled
    unmodified, gzipped, at `app/src/main/assets/cedict.dat`).
  - [HanDeDict](https://handedict.zydeo.net/), © HanDeDict contributors,
    licensed [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/)
    (bundled at `app/src/main/assets/handedict.dat`, gzipped, edit-history
    comments stripped from the [upstream file](https://github.com/gugray/HanDeDict)).
