#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

FULL=0
if [ "${1:-}" = "--full" ]; then
  FULL=1
fi

if [ -z "${ANDROID_HOME:-}" ]; then
  if [ -d "$HOME/Library/Android/sdk" ]; then
    export ANDROID_HOME="$HOME/Library/Android/sdk"
  elif [ -n "${ANDROID_SDK_ROOT:-}" ]; then
    export ANDROID_HOME="$ANDROID_SDK_ROOT"
  fi
fi

BOM_VERSION=$(sed -nE 's/^mapconductorBom *= *"([^"]+)".*/\1/p' gradle/libs.versions.toml)
if [ -z "$BOM_VERSION" ]; then
  echo "NG: mapconductorBom が gradle/libs.versions.toml にありません" >&2
  exit 1
fi

echo "== MapConductor BOM upgrade check =="
echo "BOM version (version catalog): $BOM_VERSION"
echo

TREE=$(./gradlew -q :app:dependencies --configuration debugRuntimeClasspath)

RESOLVED=$(printf '%s\n' "$TREE" \
  | sed -nE 's/.*com\.mapconductor:([a-z0-9-]+):([0-9][^ ]*).*/\1 \2/p' \
  | sort -u)

if [ -z "$RESOLVED" ]; then
  echo "NG: com.mapconductor:* が debugRuntimeClasspath から解決されていません" >&2
  exit 1
fi

echo "Resolved com.mapconductor artifacts:"
BAD=0
while read -r artifact version; do
  if [ "$version" = "$BOM_VERSION" ]; then
    printf '  OK  %-22s %s\n' "$artifact" "$version"
  else
    printf '  NG  %-22s %s (expected %s)\n' "$artifact" "$version" "$BOM_VERSION"
    BAD=1
  fi
done <<< "$RESOLVED"

echo
echo "Third-party SDKs dragged in by the BOM (not constrained by it):"
for dep in \
  "org.maplibre.gl:android-sdk" \
  "io.openmobilemaps:mapscore" \
  "com.google.android.gms:play-services-maps" \
  "org.jetbrains.kotlin:kotlin-stdlib" \
  "androidx.compose.ui:ui"; do
  selected=$(./gradlew -q :app:dependencyInsight \
    --configuration debugRuntimeClasspath \
    --dependency "$dep" 2>/dev/null | head -1 || true)
  if [ -z "$selected" ]; then
    printf '  --  %-45s (not resolved)\n' "$dep"
  else
    printf '  %-45s %s\n' "$dep" "${selected##*:}"
  fi
done

echo
if [ "$BAD" -ne 0 ]; then
  echo "NG: MapConductor のモジュール間にバージョン差があります。" >&2
  exit 1
fi
echo "OK: すべての com.mapconductor:* が BOM の $BOM_VERSION に揃っています。"

if [ "$FULL" -eq 1 ]; then
  echo
  echo "== Full regression =="
  ./gradlew :app:assembleDebug :app:testDebugUnitTest
fi
