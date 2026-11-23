#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../.."
DD=.build/size
rm -rf "$DD"
xcodebuild build -scheme GeoIPHubTraffic -destination 'generic/platform=iOS' -configuration Release -derivedDataPath "$DD" \
  CLANG_ENABLE_CODE_COVERAGE=NO CLANG_COVERAGE_MAPPING=NO ENABLE_CODE_COVERAGE=NO SWIFT_OPTIMIZATION_LEVEL="${OPT:--Osize}" -quiet
O=$(find "$DD" -name GeoIPHubTraffic.o -path '*Release-iphoneos*' | head -1)
SDK=$(xcrun --sdk iphoneos --show-sdk-path)
TC=$(dirname "$(xcrun -f swiftc)")/../lib/swift/iphoneos
xcrun --sdk iphoneos clang -target arm64-apple-ios15.0 -dynamiclib "$O" -o "$DD/libGeoIPHubTraffic.dylib" \
  -L"$TC" -L"$SDK/usr/lib/swift" -Wl,-dead_strip \
  -framework Foundation -framework UIKit -framework Network -framework CallKit -framework CoreMotion -framework DeviceCheck \
  -framework LocalAuthentication -framework CoreLocation -framework Security -framework CryptoKit -framework CFNetwork 2>/dev/null
xcrun strip -x "$DD/libGeoIPHubTraffic.dylib"
read -r TEXT DATA _ < <(xcrun size "$DD/libGeoIPHubTraffic.dylib" | tail -1)
echo "arm64 ${OPT:--Osize}: __TEXT $TEXT + __DATA $DATA = $((TEXT + DATA)) bytes (file $(stat -f%z "$DD/libGeoIPHubTraffic.dylib"))"
SECT=$(xcrun size -m "$DD/libGeoIPHubTraffic.dylib" | awk '/Section/ {s += $NF} END {print s}')
echo "arm64 ${OPT:--Osize}: sections $SECT bytes (__text $(xcrun size -m "$DD/libGeoIPHubTraffic.dylib" | awk '/Section __text:/ {print $NF}'))"
