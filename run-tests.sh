#!/bin/sh
# 테스트 실행: src 와 test 를 함께 컴파일하고 test/forthparty/*Test.java 를 하나씩 실행
cd "$(dirname "$0")"
rm -rf build/test-classes && mkdir -p build/test-classes
javac -encoding UTF-8 --release 17 -d build/test-classes src/forthparty/*.java test/forthparty/*.java || exit 1
# 화면이 없는 환경(서버)에서는 가상 화면(xvfb)으로 실행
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
