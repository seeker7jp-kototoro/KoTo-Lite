import glob, os, re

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

# 2. put the app identity back: the fork renames the app so it can sit next to the
#    official build, which would make this APK a second app instead of an update
def sub(path, pairs, must=True):
    if not os.path.exists(path):
        print('note: missing', path); return
    s = rd(path)
    o = s
    for a, b in pairs:
        if a in s:
            s = s.replace(a, b)
    if s != o:
        wr(path, s); print('identity restored in', path)
    elif must:
        print('note: nothing to restore in', path)

sub('app/build.gradle', [
    ("applicationId 'org.skepsun.kotoro'", "applicationId 'org.skepsun.kototoro'"),
])
sub('app/src/main/res/values/constants.xml', [
    ('org.skepsun.kotoro.history', 'org.skepsun.kototoro.lite.history'),
    ('org.skepsun.kotoro.favourites', 'org.skepsun.kototoro.lite.favourites'),
    ('org.kotoro.sync', 'org.kototoro.sync'),
])
for f in sorted(glob.glob('app/src/main/res/values*/strings.xml')):
    s = rd(f)
    t = re.sub(r'(<string name="app_name"[^>]*>)[^<]*(</string>)', r'\1KoTo Lite\2', s)
    if t != s:
        wr(f, t); print('app_name set in', f)

# report leftovers
for dp, dn, fn in os.walk('app/src/main'):
    for f in fn:
        if not f.endswith('.kt'): continue
        fp = os.path.join(dp, f)
        t = rd(fp)
        for sym in ('PendingRemoteTranslationConsent', 'RemoteTranslationConsentDialog', 'evaluateRemoteTranslationConsent', 'isRemoteTranslationAllowed', 'TranslateVisibilityRequest'):
            if sym in t:
                print('LEFT', sym, fp)
