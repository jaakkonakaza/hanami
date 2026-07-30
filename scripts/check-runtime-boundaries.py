#!/usr/bin/env python3

import re
from pathlib import Path


ROOT = Path(__file__).resolve().parent.parent
FRONTEND_BODY_SIZE_LIMIT = 3 * 1024 * 1024
MINIMUM_MULTIPART_HEADROOM = 512 * 1024
MAXIMUM_FRONTEND_BODY_SIZE_LIMIT = 4 * 1024 * 1024


def service(compose: str, name: str, next_name: str | None) -> str:
    start = compose.index(f"  {name}:\n")
    end = len(compose) if next_name is None else compose.index(f"  {next_name}:\n", start)
    return compose[start:end]


def environment(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#") and "=" in line:
            key, value = line.split("=", 1)
            values[key] = value
    return values


def main() -> None:
    compose = (ROOT / "docker-compose.yml").read_text(encoding="utf-8")
    dev_compose = (ROOT / "docker-compose.dev.yml").read_text(encoding="utf-8")
    database = service(compose, "db", "backend")
    backend = service(compose, "backend", "frontend")
    frontend = service(compose, "frontend", "caddy")
    caddy = service(compose, "caddy", "docs")
    plus = service(dev_compose, "plus", None)
    body_limit_definition = (
        f"BODY_SIZE_LIMIT: ${{BODY_SIZE_LIMIT:-{FRONTEND_BODY_SIZE_LIMIT}}}"
    )
    if body_limit_definition not in frontend:
        raise AssertionError(f"docker-compose.yml must set {body_limit_definition}")
    for path in (ROOT / ".env.example", ROOT / ".env.dev", ROOT / "frontend" / ".env.example"):
        configured = environment(path).get("BODY_SIZE_LIMIT")
        if configured != str(FRONTEND_BODY_SIZE_LIMIT):
            raise AssertionError(
                f"{path.relative_to(ROOT)} must set BODY_SIZE_LIMIT={FRONTEND_BODY_SIZE_LIMIT}"
            )
    frontend_dockerfile = (ROOT / "frontend" / "Dockerfile").read_text(encoding="utf-8")
    if f"ENV BODY_SIZE_LIMIT={FRONTEND_BODY_SIZE_LIMIT}" not in frontend_dockerfile:
        raise AssertionError("the standalone frontend image must retain the bounded body limit")
    http_routing = (
        ROOT / "backend" / "src" / "main" / "kotlin" / "http" / "HttpRouting.kt"
    ).read_text(encoding="utf-8")
    upload_limit_match = re.search(
        r"MAX_CODE_QUESTION_UPLOAD_BODY_BYTES\s*=\s*([0-9_]+)",
        http_routing,
    )
    if upload_limit_match is None:
        raise AssertionError("cannot find the backend code-question multipart limit")
    upload_limit = int(upload_limit_match.group(1).replace("_", ""))
    if FRONTEND_BODY_SIZE_LIMIT < upload_limit + MINIMUM_MULTIPART_HEADROOM:
        raise AssertionError(
            "the frontend body limit must cover the largest backend multipart body "
            f"plus {MINIMUM_MULTIPART_HEADROOM} bytes of transport headroom"
        )
    if FRONTEND_BODY_SIZE_LIMIT > MAXIMUM_FRONTEND_BODY_SIZE_LIMIT:
        raise AssertionError("the frontend body limit must remain at most 4 MiB")
    for owner, definition in (("backend", backend), ("frontend", frontend)):
        if "APLUS_URL: ${APLUS_URL:-}" not in definition:
            raise AssertionError(f"{owner} runtime must receive the same public A+ origin")
    if "    networks:\n      - database\n" not in database:
        raise AssertionError("Postgres must join only the internal database network")
    if "    networks:\n      - default\n      - database\n" not in backend:
        raise AssertionError("the backend must bridge the application and database networks")
    if "networks:\n  database:\n    internal: true\n" not in compose:
        raise AssertionError("the database Compose network must be internal")
    if "COOKIE_SECURE" in caddy or "ALLOW_INSECURE_HTTP" in caddy:
        raise AssertionError("the production edge must not allow an HTTP origin")
    if "ARG APLUS_URL" in frontend_dockerfile:
        raise AssertionError("the public A+ origin must not be embedded at frontend build time")
    svelte_config = (ROOT / "frontend" / "svelte.config.js").read_text(encoding="utf-8")
    if "process.env.APLUS_URL" in svelte_config:
        raise AssertionError("SvelteKit configuration must not bake the runtime A+ origin into the image")
    if "csrf: { trustedOrigins: ['*'] }" not in svelte_config:
        raise AssertionError("SvelteKit must defer cross-origin LTI validation to the runtime request policy")
    server_hooks = (ROOT / "frontend" / "src" / "hooks.server.ts").read_text(encoding="utf-8")
    if "sameOriginHandler(APLUS_URL)" not in server_hooks:
        raise AssertionError("the runtime request policy must validate the configured A+ origin")
    if "FRONTEND_SERVICE_SECRET" in plus:
        raise AssertionError("the A+ container must not receive the frontend service secret")
    for local_service in ("grader", "mailpit", "plus"):
        if f"  {local_service}:\n" in compose:
            raise AssertionError(f"production compose must not contain the local {local_service} service")
        if f"  {local_service}:\n" not in dev_compose:
            raise AssertionError(f"development compose must contain the local {local_service} service")
    for bind, port in (
        ("${GRADER_BIND:-127.0.0.1}", "${GRADER_PORT}:8080"),
        ("127.0.0.1", "${MAILPIT_UI_PORT}:8025"),
        ("127.0.0.1", "${MAILPIT_SMTP_PORT}:1025"),
        ("${APLUS_BIND:-127.0.0.1}", "${APLUS_PORT}:8000"),
    ):
        if f'"{bind}:{port}"' not in dev_compose:
            raise AssertionError(f"development port must bind to host loopback by default: {port}")
    development = environment(ROOT / ".env.dev")
    native_frontend = environment(ROOT / "frontend" / ".env.example")
    for name in ("APLUS_URL", "FRONTEND_SERVICE_SECRET"):
        if native_frontend.get(name) != development[name]:
            raise AssertionError(
                f"frontend/.env.example must use the Test Course {name} from .env.dev"
            )
    for name in (
        "POSTGRES_PASSWORD",
        "FRONTEND_SESSION_ENCRYPTION_KEY",
        "FRONTEND_SERVICE_SECRET",
        "LTI_CONSUMER_SECRET",
        "MANUAL_GRADING_ENCRYPTION_KEY",
        "MANUAL_GRADING_REGISTRATION_SECRET",
    ):
        if development[name] in compose:
            raise AssertionError(f"development-only {name} leaked into production compose")
    fixture_sources = (
        ROOT / "aplus" / "test-course" / "seed_test_course.py",
        ROOT / "aplus" / "test-course" / "generate_course.py",
    )
    for path in fixture_sources:
        source = path.read_text(encoding="utf-8")
        if "teacherToken" in source or "jaakkoToken" in source:
            raise AssertionError(f"{path.relative_to(ROOT)} writes A+ credentials into fixture data")
    print("Runtime configuration and fixture credential boundaries are synchronized")


if __name__ == "__main__":
    main()
