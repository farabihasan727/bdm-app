#!/usr/bin/env bash
# Downloads the official speech library that the subtitle maker needs, and makes sure it is exactly the expected file.
set -euo pipefail
cd "$(dirname "$0")/.."
version=1.12.20
sum=c8a88a8390ea699b24c49a31c56e8b2e3515c5cd5a2a49f8555a3b3fd68d253a
file=app/libs/sherpa-onnx.aar
matches() { [ -f "$file" ] && echo "$sum  $file" | sha256sum -c --status; }

if matches; then exit 0; fi
mkdir -p app/libs
curl -fL --retry 5 --retry-all-errors --retry-delay 5 -o "$file" \
  "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$version/sherpa-onnx-static-link-onnxruntime-$version.aar" \
  || { echo "GET: the speech library could not be downloaded"; exit 1; }
matches || { rm -f "$file"; echo "GET: the speech library is not the expected file"; exit 1; }
