#!/usr/bin/env python3

import json
import re
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
DIGEST = re.compile(r"@sha256:[0-9a-f]{64}(?:\s|$)")
ACTION_COMMIT = re.compile(r"^\s*-?\s*uses:\s+\S+@[0-9a-f]{40}(?:\s|$)")
IMAGE_VARIABLE = re.compile(r"^[A-Z][A-Z0-9_]*IMAGE:")
LOCAL_RUNTIME_IMAGES = {
    "hanami-scala-cli-grader:1.14.0",
}


def source_files() -> list[Path]:
    files = list(ROOT.glob("**/Dockerfile*"))
    files += list(ROOT.glob("**/*.yml"))
    files += list(ROOT.glob("**/*.yaml"))
    files += list(ROOT.glob("**/*.sh"))
    excluded = {"node_modules", "build", "_build", ".svelte-kit", ".claude"}
    return sorted(path for path in files if not (excluded & set(path.relative_to(ROOT).parts)))


def main() -> None:
    failures: list[str] = []
    for path in source_files():
        stages: set[str] = set()
        for line_number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            stripped = line.strip()
            if stripped.startswith("# syntax="):
                if not DIGEST.search(line):
                    failures.append(f"{path.relative_to(ROOT)}:{line_number}: unpinned build image")
            if stripped.startswith("FROM "):
                parts = stripped.split()
                source = parts[1]
                if source not in stages and not DIGEST.search(line):
                    failures.append(f"{path.relative_to(ROOT)}:{line_number}: unpinned build image")
                if len(parts) >= 4 and parts[-2].upper() == "AS":
                    stages.add(parts[-1])
            if stripped.startswith("image:"):
                image = stripped.removeprefix("image:").strip()
                if image not in LOCAL_RUNTIME_IMAGES and not DIGEST.search(line):
                    failures.append(f"{path.relative_to(ROOT)}:{line_number}: unpinned runtime image")
            if IMAGE_VARIABLE.match(stripped) and not DIGEST.search(line):
                failures.append(f"{path.relative_to(ROOT)}:{line_number}: unpinned tool image")
            if stripped.startswith("- img:") or stripped.startswith("img:"):
                if not DIGEST.search(line):
                    failures.append(f"{path.relative_to(ROOT)}:{line_number}: unpinned course image")
            if "apluslms/compile-rst:" in line and not DIGEST.search(line):
                failures.append(f"{path.relative_to(ROOT)}:{line_number}: unpinned compile image")
            if "uses:" in stripped and not ACTION_COMMIT.match(line):
                failures.append(f"{path.relative_to(ROOT)}:{line_number}: action is not pinned to a commit")
    package = json.loads((ROOT / "frontend" / "package.json").read_text(encoding="utf-8"))
    playwright_version = package["devDependencies"]["playwright"]
    playwright_pattern = re.compile(
        rf"mcr\.microsoft\.com/playwright:v{re.escape(playwright_version)}-noble@sha256:[0-9a-f]{{64}}"
    )
    playwright_refs: list[str] = []
    for path in (ROOT / "frontend" / "Dockerfile", ROOT / ".github" / "workflows" / "ci.yml"):
        matches = playwright_pattern.findall(path.read_text(encoding="utf-8"))
        if len(matches) != 1:
            failures.append(
                f"{path.relative_to(ROOT)}: expected one Playwright {playwright_version} image"
            )
        else:
            playwright_refs.append(matches[0])
    if len(playwright_refs) == 2 and len(set(playwright_refs)) != 1:
        failures.append("frontend Dockerfile and CI must use the same Playwright image digest")
    if failures:
        raise SystemExit("\n".join(failures))
    print("All build, runtime, and CI action references are immutable")


if __name__ == "__main__":
    main()
