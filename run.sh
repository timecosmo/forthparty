#!/bin/sh
# Compile and run (needs JDK 17+)
cd "$(dirname "$0")"
javac -encoding UTF-8 -d out src/forthparty/*.java && java -cp out forthparty.App data
