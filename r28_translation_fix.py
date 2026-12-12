#!/usr/bin/env python3
"""KoTo Lite r28: a manga that is already Arabic is left alone.

A page whose recognised text is mostly Arabic is skipped before any translation, with a line in the
trail, and a title can be excluded from translation with a switch of its own.
"""
import sys

ACTIVITY = 'app/src/main/kotlin/org/skepsun/kototoro/reader/ui/ReaderActivity.kt'
GRADLE = 'app/build.gradle'


def die(message):
    print('r28: ' + message)
    sys.exit(1)


def rep(path, old, new, count=1):
    with open(path, encoding='utf-8') as handle:
        text = handle.read()
    found = text.count(old)
    if found != count:
        die('%s: expected %d occurrence(s) of %r, found %d' % (path, count, old[:70], found))
    with open(path, 'w', encoding='utf-8') as handle:
        handle.write(text.replace(old, new))


# 1. the reader tells the translator which title it has open, so the per-title switch knows it
rep(ACTIVITY,
    '        viewModel.mangaDetails\n'
    '            .onEach { details ->\n'
    '                composeReaderController.updateChapterPanel {\n'
    '                    copy(downloadedFilterVisible = details?.local != null)\n'
    '                }\n'
    '            }\n'
    '            .launchIn(lifecycleScope)\n',
    '        viewModel.mangaDetails\n'
    '            .onEach { details ->\n'
    '                composeReaderController.updateChapterPanel {\n'
    '                    copy(downloadedFilterVisible = details?.local != null)\n'
    '                }\n'
    '                details?.id?.let { id ->\n'
    '                    org.skepsun.kototoro.reader.mangatranslate.TranslateSettings\n'
    '                        .setCurrentMangaId(this@ReaderActivity, id)\n'
    '                }\n'
    '            }\n'
    '            .launchIn(lifecycleScope)\n')

# 2. versionCode 1313 (r27) -> 1314
rep(GRADLE, '\t\tversionCode = 1313', '\t\tversionCode = 1314')

print('r28: Arabic pages skipped, per-title switch, versionCode 1314')
