#!/usr/bin/env python3
"""KoTo Lite r23: the sweep only sweeps pictures, so a translated chapter keeps its mark.

The cache carries the change; this only moves the version on.
"""
import sys

GRADLE = 'app/build.gradle'


def rep(path, old, new, count=1):
    with open(path, encoding='utf-8') as handle:
        text = handle.read()
    found = text.count(old)
    if found != count:
        print('r23: %s: expected %d occurrence(s) of %r, found %d' % (path, count, old[:60], found))
        sys.exit(1)
    with open(path, 'w', encoding='utf-8') as handle:
        handle.write(text.replace(old, new))


rep(GRADLE, '\t\tversionCode = 1308', '\t\tversionCode = 1309')

print('r23: the sweep keeps chapter markers and page lists, versionCode 1309')
