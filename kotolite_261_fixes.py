#!/usr/bin/env python3
"""Seams between upstream 2.6.1 and the manga-only fork that the merge left inconsistent.

1. The reader subtree comes from the fork side. Upstream's reader files are wired to
   the translation pipeline this build removes (ReaderActivity, ComposeReaderController,
   PageLoader and the compose scenes all call into it), so merging the fork's deletion of
   that pipeline into upstream's newer reader files leaves hybrids that reference helpers
   neither side defines. The fork's reader is internally consistent and translation-free.
2. MainShellScene.kt comes from upstream: the merge produced a hybrid calling view-model
   members that only upstream's version defines.
3. LocalManga.kt comes from the fork: it carries the modifiedAt field that the fork's
   LocalMangaRepository (kept by the merge) reads.
"""
import os
import subprocess
import sys

FORK = 'refs/remotes/fork/manga-only'
READER_MARKERS = ('/kototoro/reader/', '/reader-core/', '/reader-novel/')
FROM_FORK = [
    'app/src/main/kotlin/org/skepsun/kototoro/local/domain/model/LocalManga.kt',
]
FROM_UPSTREAM = [
    'app/src/main/kotlin/org/skepsun/kototoro/main/ui/compose/MainShellScene.kt',
]


def take(rev, path):
    if not os.path.exists(path):
        return False
    r = subprocess.run(['git', 'checkout', rev, '--', path], capture_output=True, text=True)
    if r.returncode != 0:
        print('could not take', rev, 'version of', path, r.stderr.strip()[:160])
        return False
    return True


def main():
    upstream_sha = ''
    if os.path.exists('/tmp/upstream_sha'):
        upstream_sha = open('/tmp/upstream_sha').read().strip()

    taken = 0
    for p in FROM_UPSTREAM:
        if upstream_sha and take(upstream_sha, p):
            taken += 1
    for p in FROM_FORK:
        if take(FORK, p):
            taken += 1

    listing = subprocess.run(['git', 'ls-tree', '-r', '--name-only', FORK],
                             capture_output=True, text=True)
    if listing.returncode != 0:
        print('could not list the fork tree:', listing.stderr.strip()[:200])
        return 1
    reader = [p for p in listing.stdout.split()
              if p.endswith('.kt') and any(m in p for m in READER_MARKERS)]
    for p in reader:
        if take(FORK, p):
            taken += 1
    print('seam files taken:', taken, '(reader files from fork:', len(reader), ')')
    return 0


if __name__ == '__main__':
    sys.exit(main())
