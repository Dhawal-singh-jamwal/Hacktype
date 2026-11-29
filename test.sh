#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
javac --add-modules jdk.httpserver -d build src/Hacktype.java src/Json.java src/LocalApi.java src/SpeedTrace.java src/SettingsStore.java tests/SmokeTest.java tests/JsonTest.java tests/LocalApiTest.java tests/SpeedTraceTest.java tests/SettingsStoreTest.java tests/ThemeContrastTest.java
cp resources/words.txt build/words.txt
smoke_dir=$(mktemp -d /tmp/hacktype-smoke.XXXXXX)
trap 'rm -rf "$smoke_dir"' EXIT
(cd "$smoke_dir" && java --add-modules jdk.httpserver -cp "$OLDPWD/build" SmokeTest)
java -cp build JsonTest
java -cp build SpeedTraceTest
(cd "$smoke_dir" && java -cp "$OLDPWD/build" SettingsStoreTest)
java -cp build ThemeContrastTest web/desktop.css
(cd "$smoke_dir" && java --add-modules jdk.httpserver -cp "$OLDPWD/build" LocalApiTest)
fx_lib=${PATH_TO_FX:-}
if [[ -z "$fx_lib" ]]; then
  for candidate in /usr/lib/jvm/*-openjfx/lib /usr/share/openjfx/lib; do
    if [[ -f "$candidate/javafx.controls.jar" ]]; then fx_lib=$candidate; break; fi
  done
fi
if [[ ! -f "$fx_lib/javafx.controls.jar" ]]; then
  echo "JavaFX SDK not found; desktop compile check unavailable." >&2
  exit 1
fi
javac --module-path "$fx_lib" --add-modules javafx.controls,jdk.httpserver -d build src/Hacktype.java src/Json.java src/LocalApi.java src/SpeedTrace.java src/SettingsStore.java src/HacktypeFx.java src/DesktopMain.java
echo "PASS JavaFX desktop compilation"
if command -v node >/dev/null; then node --check web/app.js; fi
