#!/usr/bin/env python3

import argparse
import os
import re
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
TEXT_SUFFIXES = {".css", ".html", ".js", ".json", ".map", ".txt", ".xml"}
FORBIDDEN = {
    b"X-Hanami-Frontend-Secret": "frontend service authentication header",
    b"FRONTEND_SERVICE_SECRET": "frontend service secret variable",
    b"/internal/frontend": "private Ktor route",
    b"$env/dynamic/private": "private SvelteKit environment module",
    b"$env/static/private": "private SvelteKit environment module",
    b"node_modules/shiki": "Shiki client module",
    b"@shikijs": "Shiki client module",
}
TOKEN = re.compile(rb"(?i)(?:authorization.{0,24}token\s+|[\"'](?:teacher|jaakko)?token[\"']\s*:)\s*[\"']?[0-9a-f]{40}")
SECRET_VARIABLES = (
    "FRONTEND_SERVICE_SECRET",
    "FRONTEND_SESSION_ENCRYPTION_KEY",
    "LTI_CONSUMER_SECRET",
    "MANUAL_GRADING_ENCRYPTION_KEY",
    "MANUAL_GRADING_REGISTRATION_SECRET",
)


def scan(root: Path) -> list[str]:
    if not root.is_dir():
        return [f"client artifact directory does not exist: {root}"]
    failures: list[str] = []
    configured_secrets = {
        value.encode(): name
        for name in SECRET_VARIABLES
        if len(value := os.environ.get(name, "")) >= 12
    }
    for path in sorted(file for file in root.rglob("*") if file.is_file() and file.suffix in TEXT_SUFFIXES):
        content = path.read_bytes()
        relative = path.relative_to(root)
        for marker, description in FORBIDDEN.items():
            if marker in content:
                failures.append(f"{relative}: contains {description}")
        if TOKEN.search(content):
            failures.append(f"{relative}: contains a raw A+ token-shaped credential")
        for secret, name in configured_secrets.items():
            if secret in content:
                failures.append(f"{relative}: contains the configured {name} value")
    return failures


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("root", nargs="?", type=Path, default=ROOT / "frontend" / "build" / "client")
    args = parser.parse_args()
    failures = scan(args.root.resolve())
    if failures:
        raise SystemExit("\n".join(failures))
    print(f"Client artifact boundary passed for {args.root}")


if __name__ == "__main__":
    main()
