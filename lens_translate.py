"""Wire the keyless Lens translation path into the patched reader tree.

Runs after manga_postfix.py, so the sources land outside the reader/translate package the
manga-only fork deletes.
"""
import os
import shutil

HERE = os.path.dirname(os.path.abspath(__file__))
APP = 'app/src/main/kotlin/org/skepsun/kototoro'
LENS_DIR = APP + '/reader/lens'
PIPELINE = APP + '/reader/ui/compose/ComposeReaderImagePipeline.kt'
ACTIVITY = APP + '/reader/ui/ReaderActivity.kt'
SETTINGS = APP + '/core/prefs/AppSettings.kt'
STRINGS = 'app/src/main/res/values/strings.xml'


def rd(path):
    with open(path, encoding='utf-8') as f:
        return f.read()


def wr(path, text):
    with open(path, 'w', encoding='utf-8') as f:
        f.write(text)


def indent_of(line):
    return line[:len(line) - len(line.lstrip())]


def insert_after(lines, match, block, limit=None):
    """Insert block (a list of source lines, unindented) after the first matching line."""
    seen = 0
    for i, line in enumerate(lines):
        if match(line):
            seen += 1
            if limit is not None and seen < limit:
                continue
            pad = indent_of(line)
            extra = [pad + b if b else b for b in block]
            return lines[:i + 1] + extra + lines[i + 1:], i
    raise SystemExit('anchor not found: ' + repr(block[0]))


def replace_line(lines, strip_value, block):
    for i, line in enumerate(lines):
        if line.strip() == strip_value:
            pad = indent_of(line)
            return lines[:i] + [pad + b if b else b for b in block] + lines[i + 1:]
    raise SystemExit('line not found: ' + strip_value)


# 1. copy the Kotlin sources into the tree
os.makedirs(LENS_DIR, exist_ok=True)
source_dir = os.path.join(HERE, 'lens')
names = sorted(n for n in os.listdir(source_dir) if n.endswith('.kt'))
if not names:
    raise SystemExit('no lens sources found in ' + source_dir)
for name in names:
    shutil.copyfile(os.path.join(source_dir, name), os.path.join(LENS_DIR, name))
print('lens sources:', ', '.join(names))

# 2. image pipeline: translate the page right after the original is ready
lines = rd(PIPELINE).split('\n')
if not any('reader.lens.LensPageTranslator' in line for line in lines):
    lines, _ = insert_after(
        lines,
        lambda line: line.strip() == 'import org.skepsun.kototoro.core.util.ext.isFileUri',
        ['import org.skepsun.kototoro.reader.lens.LensPageTranslator'],
    )
lines, _ = insert_after(
    lines,
    lambda line: line.strip() == 'fun cachedState(pageKey: Long): ComposeReaderImageState? = null',
    ['', 'fun invalidateTranslations() = Unit'],
)
lines, _ = insert_after(
    lines,
    lambda line: line.strip() == 'override fun cachedState(pageKey: Long): ComposeReaderImageState? = stateCache[pageKey]',
    [
        '',
        'override fun invalidateTranslations() {',
        '\tstateCache.clear()',
        '\tdisplayCache.clear()',
        '}',
    ],
)
hook = [
    'if (!isAnimated && settings.isReaderTranslationEnabled) {',
    '\tval translated = try {',
    '\t\tLensPageTranslator.translate(context, page.readerKey, display)',
    '\t} catch (e: CancellationException) {',
    '\t\tthrow e',
    '\t} catch (e: Exception) {',
    '\t\tnull',
    '\t}',
    '\tif (translated != null) {',
    '\t\tval enhanced = ComposeReaderImageState.EnhancedReady(display, translated, false)',
    '\t\tstateCache[page.readerKey] = enhanced',
    '\t\tsend(enhanced)',
    '\t}',
    '}',
]
target = None
for i, line in enumerate(lines):
    if line.strip() == 'send(ready)':
        prev = lines[i - 1].strip() if i else ''
        if prev == 'stateCache[page.readerKey] = ready':
            target = i
            break
if target is None:
    raise SystemExit('pipeline hook anchor not found')
pad = indent_of(lines[target])
lines = lines[:target + 1] + [pad + h if h else h for h in hook] + lines[target + 1:]
wr(PIPELINE, '\n'.join(lines))
print('pipeline: translation hook wired')

# 3. reader activity: make the translation action real
lines = rd(ACTIVITY).split('\n')
if not any('reader.lens.LensPageTranslator' in line for line in lines):
    lines, _ = insert_after(
        lines,
        lambda line: line.strip() == 'import org.skepsun.kototoro.core.prefs.AppSettings',
        ['import org.skepsun.kototoro.reader.lens.LensPageTranslator'],
    )
lines = replace_line(lines, 'onTranslate = {},', ['onTranslate = ::onTranslateClick,'])
lines = replace_line(lines, 'onTranslateLongClick = { false },', ['onTranslateLongClick = ::onTranslateLongClick,'])
lines = replace_line(lines, 'onTranslation = {},', ['onTranslation = ::onTranslateClick,'])
lines = replace_line(
    lines,
    'translateRequestedVisible = false,',
    ['translateRequestedVisible = true,', 'translateActive = settings.isReaderTranslationEnabled,'],
)
lines = replace_line(
    lines,
    'override fun onTranslateClick() = Unit',
    [
        'override fun onTranslateClick() {',
        '\tval enabled = !settings.isReaderTranslationEnabled',
        '\tsettings.isReaderTranslationEnabled = enabled',
        '\tLensPageTranslator.clearCache(this)',
        '\tcomposeReaderImagePipeline.invalidateTranslations()',
        '\tcomposeReaderController.updateActions { copy(translateActive = enabled) }',
        '\tcomposeReaderController.showMessage(',
        '\t\tgetString(if (enabled) R.string.reader_translation_on_toast else R.string.reader_translation_off_toast),',
        '\t)',
        '}',
    ],
)
lines = replace_line(
    lines,
    'override fun onTranslateLongClick(): Boolean = false',
    ['override fun onTranslateLongClick(): Boolean {', '\tonTranslateClick()', '\treturn true', '}'],
)
wr(ACTIVITY, '\n'.join(lines))
print('activity: translation action wired')

# 4. on by default, so a fresh install translates with no setup
text = rd(SETTINGS)
old = 'prefs.getBoolean(KEY_READER_TRANSLATION_ENABLED, false)'
if old in text:
    text = text.replace(old, 'prefs.getBoolean(KEY_READER_TRANSLATION_ENABLED, true)')
    wr(SETTINGS, text)
    print('settings: page translation on by default')
elif 'prefs.getBoolean(KEY_READER_TRANSLATION_ENABLED, true)' not in text:
    raise SystemExit('translation default not found in AppSettings')

# 5. strings
text = rd(STRINGS)
old_summary = 'Use on-device OCR and translation, with optional API fallback'
if old_summary in text:
    text = text.replace(
        old_summary,
        'Reads the page lettering with Google Lens and draws the Arabic text into the bubbles, no setup needed',
    )
if 'reader_translation_on_toast' not in text:
    extra = (
        '\t<string name="reader_translation_on_toast">Page translation on</string>\n'
        '\t<string name="reader_translation_off_toast">Page translation off</string>\n'
    )
    text = text.replace('</resources>', extra + '</resources>', 1)
wr(STRINGS, text)
print('strings: updated')
print('lens translation wired')
