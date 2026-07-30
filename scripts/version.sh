#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

check() {
  local expected frontend backend bun docker_bun
  expected="$(tr -d '[:space:]' < "$ROOT/VERSION")"
  frontend="$(sed -n 's/^[[:space:]]*"version": "\([^"]*\)",*$/\1/p' "$ROOT/frontend/package.json")"
  backend="$(sed -n 's/^version = "\([^"]*\)"$/\1/p' "$ROOT/backend/build.gradle.kts")"
  bun="$(tr -d '[:space:]' < "$ROOT/.bun-version")"
  docker_bun="$({
    sed -n 's/^FROM oven\/bun:\([^@ ]*\)@[^ ]*.*$/\1/p' "$ROOT/frontend/Dockerfile"
    sed -n 's/^FROM oven\/bun:\([^@ ]*\)@[^ ]*.*$/\1/p' "$ROOT/docs/Dockerfile"
  } | sort -u)"

  if [[ -z "$expected" || -z "$frontend" || -z "$backend" ]]; then
    echo "Unable to read every Hanami version source." >&2
    exit 1
  fi
  if [[ "$frontend" != "$expected" || "$backend" != "$expected" ]]; then
    echo "Hanami version mismatch: VERSION=$expected frontend=$frontend backend=$backend" >&2
    echo "Run scripts/version.sh set $expected to synchronize them." >&2
    exit 1
  fi
  if [[ -z "$bun" || "$docker_bun" != "$bun" ]]; then
    echo "Bun version mismatch: .bun-version=$bun Dockerfiles=$docker_bun" >&2
    exit 1
  fi
  echo "Hanami version $expected is synchronized."
}

set_version() {
  local version="${1:-}"
  if [[ ! "$version" =~ ^[0-9]{4}\.([1-9]|1[0-2])\.[0-9]+$ ]]; then
    echo "Usage: scripts/version.sh set YYYY.M.PATCH" >&2
    exit 2
  fi
  ROOT="$ROOT" VERSION="$version" bun -e '
    const root = process.env.ROOT;
    const version = process.env.VERSION;
    const packagePath = `${root}/frontend/package.json`;
    const gradlePath = `${root}/backend/build.gradle.kts`;
    const pkg = await Bun.file(packagePath).json();
    pkg.version = version;
    await Bun.write(packagePath, `${JSON.stringify(pkg, null, "\t")}\n`);
    const gradle = await Bun.file(gradlePath).text();
    if (!/^version = "[^"]+"$/m.test(gradle)) throw new Error("Could not find backend Gradle version");
    await Bun.write(gradlePath, gradle.replace(/^version = "[^"]+"$/m, `version = "${version}"`));
    await Bun.write(`${root}/VERSION`, `${version}\n`);
  '
  check
}

case "${1:-check}" in
  check) check ;;
  set) set_version "${2:-}" ;;
  *) echo "Usage: scripts/version.sh {check|set YYYY.M.PATCH}" >&2; exit 2 ;;
esac
