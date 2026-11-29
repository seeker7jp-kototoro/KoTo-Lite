import os, re, sys

def rd(p): return open(p, encoding='utf-8').read()
def wr(p, s): open(p, 'w', encoding='utf-8').write(s)

K = 'app/src/main/kotlin/org/skepsun/kototoro/'

# 1. drop the whole leftover translation package
for d in (K + 'reader/translate',):
    if os.path.isdir(d):
        for dp, dn, fn in os.walk(d, topdown=False):
            for f in fn: os.remove(os.path.join(dp, f))
            for x in dn: os.rmdir(os.path.join(dp, x))
        os.rmdir(d)
        print('removed', d)

def drop_lines_with(path, needle, must=True):
    if not os.path.exists(path): return
    s = rd(path)
    lines = s.split('\n')
    kept = [l for l in lines if needle not in l]
    if len(kept) != len(lines):
        wr(path, '\n'.join(kept))
        print(f'dropped {len(lines)-len(kept)} line(s) with {needle!r} in {path}')
    elif must:
        print(f'note: no line with {needle!r} in {path}')

def drop_let_block(path, marker):
    """Remove a `xxx?.let { ... }` block, brace matched."""
    if not os.path.exists(path): return
    s = rd(path)
    i = s.find(marker)
    if i < 0:
        print('note: marker not found in', path); return
    # start of the line
    ls = s.rfind('\n', 0, i) + 1
    j = s.find('{', i)
    depth = 0
    k = j
    while k < len(s):
        c = s[k]
        if c == '{': depth += 1
        elif c == '}':
            depth -= 1
            if depth == 0:
                break
        k += 1
    end = s.find('\n', k) + 1
    s = s[:ls] + s[end:]
    wr(path, s)
    print('removed let-block from', path)

# ChaptersScreenRoot: imports only
drop_lines_with(K + 'details/ui/pager/chapters/compose/ChaptersScreenRoot.kt', 'reader.translate')
# DownloadWorker: import + consent guard
drop_lines_with(K + 'download/ui/worker/DownloadWorker.kt', 'reader.translate')
p = K + 'download/ui/worker/DownloadWorker.kt'
s = rd(p)
m = re.search(r"\n[ \t]*if \(task\.kind == DownloadTaskKind\.PREPARE_TRANSLATION &&\n[^\n]*isRemoteTranslationAllowed[^\n]*\n[ \t]*\) \{\n(?:.*\n)*?[ \t]*return\n[ \t]*\}\n", s)
if m:
    s = s[:m.start()] + '\n' + s[m.end():]
    wr(p, s); print('removed consent guard from DownloadWorker')
else:
    print('note: consent guard pattern not found')
# ReaderActivity: property + dialog
p = K + 'reader/ui/ReaderActivity.kt'
drop_lines_with(p, 'pendingRemoteTranslationConsent by mutableStateOf')
drop_let_block(p, 'pendingRemoteTranslationConsent?.let')

# report leftovers
for dp, dn, fn in os.walk('app/src/main'):
    for f in fn:
        if not f.endswith('.kt'): continue
        fp = os.path.join(dp, f)
        t = rd(fp)
        for sym in ('PendingRemoteTranslationConsent', 'RemoteTranslationConsentDialog', 'evaluateRemoteTranslationConsent', 'isRemoteTranslationAllowed', 'TranslateVisibilityRequest'):
            if sym in t:
                print('LEFT', sym, fp)
