#!/usr/bin/env bash
set -euo pipefail

here="$(cd "$(dirname "$0")/.." && pwd)"
src="$here/../ios/Sources/GeoIPHubTraffic"
dst="$here/ios/GeoIPHubTrafficVendor"

if [ ! -d "$src" ]; then
  echo "Native iOS sources not found at $src" >&2
  exit 1
fi

rm -rf "$dst"
mkdir -p "$dst"
cp -R "$src/." "$dst/"

if [ -n "${GEOIPHUB_INTEGRITY_XCFRAMEWORK:-}" ]; then
  if [ -d "$GEOIPHUB_INTEGRITY_XCFRAMEWORK" ]; then
    rm -rf "$here/ios/GeoIPHubIntegrity.xcframework"
    cp -R "$GEOIPHUB_INTEGRITY_XCFRAMEWORK" "$here/ios/GeoIPHubIntegrity.xcframework"
  fi
fi

echo "Vendored $(find "$dst" -name '*.swift' | wc -l | tr -d ' ') Swift files into ios/GeoIPHubTrafficVendor"
