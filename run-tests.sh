#!/bin/sh
# Run tests: compile src and test together, then run each test/forthparty/*Test.java
cd "$(dirname "$0")"
rm -rf build/test-classes && mkdir -p build/test-classes
javac -encoding UTF-8 --release 17 -d build/test-classes src/forthparty/*.java test/forthparty/*.java || exit 1
# Without a display (e.g. a server), run under a virtual display (xvfb)
USE_XVFB=""
if [ -z "$DISPLAY" ] && command -v xvfb-run >/dev/null 2>&1; then USE_XVFB=1; fi
status=0
for f in test/forthparty/*Test.java; do
  name=$(basename "$f" .java)
  echo "== $name"
  if [ -n "$USE_XVFB" ]; then
    xvfb-run -a -s "-screen 0 1400x900x24" java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp build/test-classes forthparty.$name || status=1
  else
    java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp build/test-classes forthparty.$name || status=1
  fi
done
[ $status -eq 0 ] && echo "TESTS OK" || echo "TESTS FAILED"
exit $status
