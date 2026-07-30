from __future__ import annotations

import functools
import json
import os
import re
import urllib.parse
import urllib.error
import urllib.request

FRONTEND_PREFIX = "/internal/frontend"
SERVICE_HEADER = "X-Hanami-Frontend-Secret"
DEFAULT_BACKEND_ORIGIN = "http://localhost:8088"
FIXTURE_BACKEND_ORIGINS = "HANAMI_FIXTURE_BACKEND_ORIGINS"
LOOPBACK_HOSTS = {"localhost", "127.0.0.1", "::1"}
STRONG_NUMERIC_ETAG = re.compile(r'"[1-9][0-9]*"')


def origin(url: str) -> tuple[str, str, int]:
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in {"http", "https"} or not parsed.hostname:
        raise RuntimeError("Credential URL must use HTTP(S) and include a host")
    if parsed.username is not None or parsed.password is not None:
        raise RuntimeError("Credential URL must not contain user information")
    return parsed.scheme, parsed.hostname.lower(), parsed.port or (443 if parsed.scheme == "https" else 80)


def backend_origin(url: str) -> str:
    parsed = urllib.parse.urlsplit(url)
    normalized_origin = origin(url)
    if parsed.path not in {"", "/"} or parsed.query or parsed.fragment:
        raise RuntimeError("Hanami backend URL must contain only an origin")
    configured = set()
    for value in os.environ.get(FIXTURE_BACKEND_ORIGINS, "").split(","):
        if not value.strip():
            continue
        allowlisted = urllib.parse.urlsplit(value.strip())
        if allowlisted.path not in {"", "/"} or allowlisted.query or allowlisted.fragment:
            raise RuntimeError(f"{FIXTURE_BACKEND_ORIGINS} entries must contain only origins")
        configured.add(origin(value.strip()))
    if normalized_origin[1] not in LOOPBACK_HOSTS and normalized_origin not in configured:
        raise RuntimeError(
            f"Hanami fixture backend origin is not allowlisted; set {FIXTURE_BACKEND_ORIGINS} explicitly"
        )
    return f"{parsed.scheme}://{parsed.netloc}"


def fixture_token(name: str) -> str:
    token = os.environ.get(name, "")
    if not token:
        raise RuntimeError(f"{name} is required for Hanami fixture requests")
    return token


class SameOriginRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, file_pointer, code, message, headers, new_url):
        if request.has_header(SERVICE_HEADER) or request.get_header("Authorization", "").startswith("Bearer "):
            raise urllib.error.HTTPError(
                request.full_url,
                code,
                "Hanami frontend credential redirect rejected",
                headers,
                file_pointer,
            )
        if origin(request.full_url) != origin(new_url):
            raise urllib.error.HTTPError(
                request.full_url,
                code,
                "Cross-origin redirect rejected",
                headers,
                file_pointer,
            )
        return super().redirect_request(request, file_pointer, code, message, headers, new_url)


OPENER = urllib.request.build_opener(SameOriginRedirectHandler())


def open_url(request: urllib.request.Request, timeout: int = 30):
    return OPENER.open(request, timeout=timeout)


def request_headers(
    url: str,
    token: str | None = None,
    token_origin: str | None = None,
) -> dict[str, str]:
    parsed = urllib.parse.urlsplit(url)
    headers = {"Accept": "application/json"}
    internal = parsed.path == FRONTEND_PREFIX or parsed.path.startswith(f"{FRONTEND_PREFIX}/")
    if parsed.path.startswith(FRONTEND_PREFIX):
        segments = parsed.path.split("/")
        unsafe_path = (
            "%" in parsed.path
            or "\\" in parsed.path
            or "//" in parsed.path
            or any(segment in {".", ".."} for segment in segments)
        )
        if unsafe_path:
            raise RuntimeError("Refusing to attach Hanami frontend credentials to an unsafe path")
    if not internal:
        if token:
            if token_origin is None or origin(url) != origin(token_origin):
                raise RuntimeError("Refusing to send an A+ token to an unexpected origin")
            headers["Authorization"] = f"Token {token}"
        return headers

    if parsed.fragment:
        raise RuntimeError("Refusing to attach Hanami frontend credentials to a URL fragment")
    backend = backend_origin(os.environ.get("HANAMI_BACKEND_URL", DEFAULT_BACKEND_ORIGIN))
    if origin(url) != origin(backend):
        raise RuntimeError("Refusing to send Hanami frontend credentials to an unexpected origin")
    secret = os.environ.get("FRONTEND_SERVICE_SECRET", "")
    if not secret:
        raise RuntimeError("FRONTEND_SERVICE_SECRET is required for Hanami fixture requests")
    headers[SERVICE_HEADER] = secret
    if parsed.path != f"{FRONTEND_PREFIX}/courses/all":
        if not token:
            raise RuntimeError(f"A+ token is required for {parsed.path}")
        request_origin = f"{parsed.scheme}://{parsed.netloc}"
        headers["Authorization"] = f"Bearer {_session_id(request_origin, token, secret)}"
    return headers


def resource_revision(url: str, token: str) -> int | None:
    request = urllib.request.Request(url, headers=request_headers(url, token))
    try:
        with open_url(request) as response:
            etag = response.headers.get("ETag")
    except urllib.error.HTTPError as error:
        try:
            if error.code == 404:
                return None
            raise
        finally:
            error.close()
    if etag is None or STRONG_NUMERIC_ETAG.fullmatch(etag) is None:
        raise RuntimeError("Hanami resource response has no strong numeric ETag")
    return int(etag[1:-1])


def require_resource_revision(url: str, token: str) -> int:
    revision = resource_revision(url, token)
    if revision is None:
        raise RuntimeError(f"Hanami resource does not exist: {url}")
    return revision


def write_precondition_headers(url: str, token: str) -> dict[str, str]:
    revision = resource_revision(url, token)
    return {"If-None-Match": "*"} if revision is None else {"If-Match": f'"{revision}"'}


@functools.cache
def _session_id(origin: str, token: str, secret: str) -> str:
    request = urllib.request.Request(
        f"{origin}{FRONTEND_PREFIX}/sessions",
        data=json.dumps({"token": token}).encode(),
        method="POST",
        headers={
            "Accept": "application/json",
            "Content-Type": "application/json",
            SERVICE_HEADER: secret,
        },
    )
    with open_url(request) as response:
        session_id = json.load(response).get("sessionId")
    if not isinstance(session_id, str) or not session_id:
        raise RuntimeError("Hanami returned an invalid frontend session")
    return session_id
