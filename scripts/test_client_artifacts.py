import importlib.util
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch


MODULE_PATH = Path(__file__).with_name("check-client-artifacts.py")
SPEC = importlib.util.spec_from_file_location("check_client_artifacts", MODULE_PATH)
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class ClientArtifactTest(unittest.TestCase):
    def scan(self, content: bytes, environment: dict[str, str] | None = None) -> list[str]:
        with tempfile.TemporaryDirectory() as directory:
            Path(directory, "app.js").write_bytes(content)
            with patch.dict(os.environ, environment or {}, clear=True):
                return MODULE.scan(Path(directory))

    def test_accepts_public_client_code(self) -> None:
        self.assertEqual(self.scan(b"const api = '/_app/remote';"), [])

    def test_rejects_private_transport_and_server_markers(self) -> None:
        for marker in MODULE.FORBIDDEN:
            with self.subTest(marker=marker):
                self.assertTrue(self.scan(marker))

    def test_rejects_raw_aplus_token_shapes(self) -> None:
        self.assertTrue(self.scan(b'Authorization: Token 0123456789abcdef0123456789abcdef01234567'))

    def test_rejects_configured_secret_values(self) -> None:
        secret = "release-service-secret-value-12345"
        failures = self.scan(secret.encode(), {"FRONTEND_SERVICE_SECRET": secret})
        self.assertTrue(failures)


if __name__ == "__main__":
    unittest.main()
