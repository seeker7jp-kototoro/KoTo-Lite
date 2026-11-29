#!/bin/bash
# Apply the same edits the build applies to the notes sources, then print what is left,
# so the notes excerpt and export code can be checked without compiling.
set -euo pipefail
UP="$1"
ROOT="$(cd "$(dirname "$0")" && pwd)"
cp "$ROOT/manga_postfix.py" /tmp/manga_postfix.py
cd "$UP"
python3 /tmp/manga_postfix.py 2>&1 | sed 's/^/postfix: /' || true
N=app/src/main/kotlin/org/skepsun/kototoro/notes/ui
echo
echo '### NoteExcerptCompat.kt'
if [ -f "$N/NoteExcerptCompat.kt" ]; then
  grep -n 'fun \|class \|data class ' "$N/NoteExcerptCompat.kt"
else
  echo 'MISSING NoteExcerptCompat.kt'
fi
echo
echo '### BookNotesDetailScreen.kt: excerpt sheet wiring'
grep -n 'NoteExcerptSheet\|NoteExcerptData\|formatNoteTimestamp\|noteMarkingColor\|extractNovelBookmarkPreview\|video\.ui\|reader\.novel' "$N/BookNotesDetailScreen.kt" || true
echo
echo '### BookNotesExportHelper.kt: export path'
grep -n 'NoteExcerpt\|formatNoteTimestamp\|extractNovel\|Markdown\|markdown\|Pdf\|pdf\|Clipboard\|File(' "$N/BookNotesExportHelper.kt" || true
echo
echo '### AppNotesRoute.kt: note jump branches'
grep -n 'VideoNote\|NovelHighlight\|operation_not_supported\|openVideo\|openReader\|Toast' "$N/AppNotesRoute.kt" || true
echo
echo '### leftovers that would mean a broken reference'
grep -rn 'reader\.novel\.compose\.NovelExcerpt\|video\.ui\.compose\.formatPlaybackTime' "$N" || echo 'none'
