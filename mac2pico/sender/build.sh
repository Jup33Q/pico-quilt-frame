#!/bin/bash
# Build quilt-sender (Swift CLI, Network framework).
#
# Note: the CommandLineTools swiftc can mismatch the active MacOSX SDK on this
# machine ("SDK is not supported by the compiler"); we therefore build against
# the Xcode toolchain + its SDK when present, and keep the module cache inside
# the workspace (the DSH sandbox blocks writes to /var/folders .../ModuleCache).
set -euo pipefail
cd "$(dirname "$0")"

SWIFTC="$(xcrun --find swiftc 2>/dev/null || true)"
SDK="$(xcrun --show-sdk-path 2>/dev/null || true)"
if [ -x /Applications/Xcode.app/Contents/Developer/Toolchains/XcodeDefault.xctoolchain/usr/bin/swiftc ]; then
  XC=/Applications/Xcode.app/Contents/Developer
  SWIFTC="$XC/Toolchains/XcodeDefault.xctoolchain/usr/bin/swiftc"
  SDK="$XC/Platforms/MacOSX.platform/Developer/SDKs/MacOSX.sdk"
fi

mkdir -p .cache/module-cache
"$SWIFTC" -O \
  ${SDK:+-sdk "$SDK"} \
  -module-cache-path .cache/module-cache \
  -o quilt-sender main.swift
echo "built: $(pwd)/quilt-sender"
