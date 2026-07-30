#!/usr/bin/env bash
set -euo pipefail
docker run --rm \
  -v "$(pwd):/compile" \
  -u "$(id -u):$(id -g)" \
  -e "STATIC_CONTENT_HOST=${COURSE_STATIC_HOST:-http://localhost:8080/static/default}" \
  -e "COURSE_KEY=default" \
  apluslms/compile-rst:4.3@sha256:e9e769423f0f1746393d921f5ee5647b9d4a97dfaf1c188c86a1c15d58683d0a \
  make html
