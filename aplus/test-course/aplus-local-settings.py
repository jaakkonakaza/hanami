"""A+ settings overrides for the local test course."""

import os
from urllib.parse import urlsplit

from django.conf import global_settings

with open("/srv/aplus-cont-settings.py", encoding="utf-8") as settings_file:
    exec(compile(settings_file.read(), settings_file.name, "exec"), globals())

BASE_URL = os.environ.get("APLUS_PUBLIC_URL", "http://localhost:8000").rstrip("/")
GRADER_PUBLIC_URL = os.environ.get("GRADER_PUBLIC_URL", "http://localhost:8080")
# Test Course passwords are public and disposable. Keep existing production hashes
# readable, but make repeated fixture password writes cheap.
PASSWORD_HASHERS = [
    "django.contrib.auth.hashers.MD5PasswordHasher",
    *global_settings.PASSWORD_HASHERS,
]
REMOTE_PAGE_HOSTS_MAP = {
    **REMOTE_PAGE_HOSTS_MAP,
    "grader:8080": urlsplit(GRADER_PUBLIC_URL).netloc,
}
# Pin the assess adapter's JWT audience so the dev stack exercises the production posture:
# tokens A+ signs for other services must not verify at the adapter (ADAPTER_AUDIENCE in .env.dev).
APLUS_AUTH_LOCAL = {
    **APLUS_AUTH_LOCAL,
    "TRUSTING_REMOTES": {
        **APLUS_AUTH_LOCAL.get("TRUSTING_REMOTES", {}),
        "http://adapter:8090": "hanami-adapter",
    },
}
