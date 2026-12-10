"""Phase 1: take the tracking surfaces out of the reader's UI.

Settings entry, top-level menu row, the users/tracking screen, and the metadata (Shikimori) tab in
search. The integrations behind them stay in the tree, unreachable.
"""
import os
import re

APP = 'app/src/main/kotlin/org/skepsun/kototoro'
ROOT_SECTIONS = APP + '/settings/compose/SettingsRootSections.kt'
TOP_BAR = APP + '/main/ui/compose/KototoroTopBar.kt'
SETTINGS_ACTIVITY = APP + '/settings/SettingsActivity.kt'
DESTINATION = APP + '/settings/SettingsDestination.kt'
MAIN_ACTIVITY = APP + '/main/ui/MainActivity.kt'
GRADLE = 'app/build.gradle'
DELETE = [
    APP + '/settings/UsersSettingsRoute.kt',
    APP + '/settings/compose/UsersSettingsScreen.kt',
]


def rd(p):
    with open(p, encoding='utf-8') as f:
        return f.read()


def wr(p, s):
    with open(p, 'w', encoding='utf-8') as f:
        f.write(s)


def drop_item(text, start_marker):
    """Remove one call/block, found by its first line, up to and including its closing '),'."""
    start = text.index(start_marker)
    consumed = 0
    for line in text[start:].split('\n'):
        consumed += len(line) + 1
        if line.strip() == '),':
            return text[:start] + text[start + consumed:]
    raise AssertionError('no closing for ' + start_marker)


# 1. settings root entry
s = rd(ROOT_SECTIONS)
s = drop_item(s, 'settingsRootItem(\n                key = "tracking_accounts"')
wr(ROOT_SECTIONS, s)
print('settings root: tracking entry removed')

# 2. top bar menu row
s = rd(TOP_BAR)
s = drop_item(s, 'CompactDropdownMenuItem(\n                        text = { CompactDropdownMenuText(stringResource(R.string.tracking_accounts)) }')
wr(TOP_BAR, s)
print('top bar: tracking row removed')

# 3. settings screen: unreachable and harmless, destination kept so nothing else breaks
s = rd(SETTINGS_ACTIVITY)
start = s.index('            SettingsDestination.UsersSettings -> RenderComposeSection(')
end = s.index('            SettingsDestination.SpacesSettings ->', start)
s = s[:start] + '            SettingsDestination.UsersSettings -> Unit\n' + s[end:]
imports = [line for line in s.split('\n') if 'settings.UsersSettingsRoute' in line]
for line in imports:
    s = s.replace(line + '\n', '', 1)
wr(SETTINGS_ACTIVITY, s)
print('settings activity: users screen unreachable')

for path in DELETE:
    if os.path.exists(path):
        os.remove(path)
        print('deleted', os.path.basename(path))

# 4. metadata (Shikimori) tab in search: never hand the overlay a metadata service
s = rd(MAIN_ACTIVITY)
old = '                    activeMetadataService = activeMetadataService,'
assert old in s
s = s.replace(old, '                    activeMetadataService = null,', 1)
wr(MAIN_ACTIVITY, s)
print('search: metadata tab disabled')

# 5. versionCode bump so it installs over 2.6.5
s = rd(GRADLE)
m = re.search(r'versionCode = (\d+)', s)
assert m
code = int(m.group(1))
s = s[:m.start()] + 'versionCode = %d' % (code + 1) + s[m.end():]
wr(GRADLE, s)
print('versionCode %d -> %d' % (code, code + 1))
