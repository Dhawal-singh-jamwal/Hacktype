#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
fx_lib=${PATH_TO_FX:-}
if [[ -z "$fx_lib" ]]; then
  for candidate in /usr/lib/jvm/*-openjfx/lib /usr/share/openjfx/lib; do
    if [[ -f "$candidate/javafx.controls.jar" ]]; then fx_lib=$candidate; break; fi
  done
fi
if [[ ! -f "$fx_lib/javafx.controls.jar" ]]; then
  echo "JavaFX SDK not found. Install java-openjfx-bin or set PATH_TO_FX to the SDK lib directory." >&2
  exit 1
fi
javac --module-path "$fx_lib" --add-modules javafx.controls,jdk.httpserver -d build src/Hacktype.java src/Json.java src/LocalApi.java src/SpeedTrace.java src/SettingsStore.java src/HacktypeFx.java src/DesktopMain.java
cp resources/words.txt build/words.txt
exec java --enable-native-access=javafx.graphics --module-path "$fx_lib" --add-modules javafx.controls,jdk.httpserver -cp build DesktopMain
