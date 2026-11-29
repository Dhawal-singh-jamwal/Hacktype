#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
javac --add-modules jdk.httpserver -d build src/Hacktype.java
cp resources/words.txt build/words.txt
exec java --add-modules jdk.httpserver -cp build Hacktype
