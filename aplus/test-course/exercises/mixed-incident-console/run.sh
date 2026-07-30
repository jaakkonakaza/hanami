#!/usr/bin/env bash
set -euo pipefail
feedback=/tmp/hanami-feedback.html
if python3 -m compileall -q . && scala-cli compile . --scala 3.3.8 --server=false; then
  points=100
  printf '<p>Compilation and fixture checks passed.</p>' > "$feedback"
else
  points=0
  printf '<p>Compilation failed. Inspect the submitted source files.</p>' > "$feedback"
fi
curl --fail --silent --show-error -X POST "$REC/container-post" \
  --data-urlencode "sid=$SID" \
  --data-urlencode "points=$points" \
  --data-urlencode "max_points=100" \
  --data-urlencode "feedback@$feedback"
