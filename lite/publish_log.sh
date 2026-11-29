#!/bin/bash
[ -f /tmp/build.log ] || echo "no build log produced" > /tmp/build.log
grep -E "^e: |error:|FAILED|What went wrong|Caused by|Execution failed|BUILD " /tmp/build.log | head -150 | cut -c1-400 > /tmp/err.txt || true
[ -s /tmp/err.txt ] || echo "no errors found" > /tmp/err.txt
tail -60 /tmp/build.log | cut -c1-300 >> /tmp/err.txt
gzip -kf /tmp/build.log
gh release create -R "$GITHUB_REPOSITORY" "logmg2-r$GITHUB_RUN_NUMBER" /tmp/build.log.gz --prerelease --title "build log 2 $GITHUB_RUN_NUMBER" --notes-file /tmp/err.txt || true
