#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../.."
BUDGET_O_KB="${BUDGET_O_KB:-585}"
BUDGET_OSIZE_KB="${BUDGET_OSIZE_KB:-500}"
SDK=$(xcrun --sdk iphoneos --show-sdk-path)
TC=$(dirname "$(xcrun -f swiftc)")/../lib/swift/iphoneos
fail=0

measure() {
  local opt=$1 budget_kb=$2 label=$3
  local dd=.build/size$opt
  rm -rf "$dd"
  xcodebuild build -scheme GeoIPHubTraffic -destination 'generic/platform=iOS' -configuration Release -derivedDataPath "$dd" \
    CLANG_ENABLE_CODE_COVERAGE=NO CLANG_COVERAGE_MAPPING=NO ENABLE_CODE_COVERAGE=NO SWIFT_OPTIMIZATION_LEVEL="$opt" -quiet
  local o lib
  o=$(find "$dd" -name GeoIPHubTraffic.o -path '*Release-iphoneos*' | head -1)
  lib="$dd/libGeoIPHubTraffic.dylib"
  xcrun --sdk iphoneos clang -target arm64-apple-ios15.0 -dynamiclib "$o" -o "$lib" \
    -L"$TC" -L"$SDK/usr/lib/swift" -Wl,-dead_strip \
    -framework Foundation -framework UIKit -framework Network -framework CallKit -framework CoreMotion -framework DeviceCheck \
    -framework LocalAuthentication -framework CoreLocation -framework Security -framework CryptoKit -framework CFNetwork 2>/dev/null
  xcrun strip -x "$lib"
  local sect segs text
  sect=$(xcrun size -m "$lib" | awk '/^Segment __LINKEDIT/ {skip=1} /^Segment / && !/__LINKEDIT/ {skip=0} /Section/ && !skip {s += $NF} END {print s}')
  segs=$(xcrun size -m "$lib" | awk '/^Segment / && !/__LINKEDIT/ && !/__PAGEZERO/ {sub(":", "", $2); printf "%s %s  ", $2, $3}')
  text=$(xcrun size -m "$lib" | awk '/Section __text:/ {print $NF}')
  printf "arm64 %s (%s): %d bytes = %.1f KB in sections (__text %d), budget %d KB\n" "$opt" "$label" "$sect" "$(echo "$sect / 1024" | bc -l)" "$text" "$budget_kb"
  echo "  segments: $segs"
  echo "  stripped dylib file: $(stat -f%z "$lib") bytes"
  if [ "$sect" -gt $((budget_kb * 1024)) ]; then
    echo "  over budget" >&2
    fail=1
  fi
}

measure -O "$BUDGET_O_KB" "Swift Package Manager default"
measure -Osize "$BUDGET_OSIZE_KB" "CocoaPods wrappers, Release"
exit $fail
