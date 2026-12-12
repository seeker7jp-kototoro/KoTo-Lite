#!/usr/bin/env python3
"""KoTo Lite r22: the translation fits inside its box again, at the earlier size.

The renderer carries the change; this only moves the version on.
"""
import sys

GRADLE = 'app/build.gradle'


def rep(path, old, new, count=1):
    with open(path, encoding='utf-8') as handle:
        text = handle.read()
    found = text.count(old)
    if found != count:
        print('r22: %s: expected %d occurrence(s) of %r, found %d' % (path, count, old[:60], found))
        sys.exit(1)
    with open(path, 'w', encoding='utf-8') as handle:
        handle.write(text.replace(old, new))


rep(GRADLE, '\t\tversionCode = 1307', '\t\tversionCode = 1308')

print('r22: text fits inside its box, size capped at 44, versionCode 1308')
