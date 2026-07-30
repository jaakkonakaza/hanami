from __future__ import annotations

import urllib.parse

JAVASCRIPT_MAX_SAFE_INTEGER = 9_007_199_254_740_991
MAX_FILE_KEY_CHARS = 2_048


def _positive_safe_id(value: int, label: str) -> int:
    if type(value) is not int or value < 1 or value > JAVASCRIPT_MAX_SAFE_INTEGER:
        raise ValueError(f"Invalid {label}")
    return value


def _encoded_path(value: str, label: str) -> str:
    if (
        not isinstance(value, str)
        or any(
            not segment
            or segment in {".", ".."}
            or "\\" in segment
            or any(ord(character) <= 0x1F or 0x7F <= ord(character) <= 0x9F for character in segment)
            for segment in value.split("/")
        )
    ):
        raise ValueError(f"Invalid {label}")
    return urllib.parse.quote(value, safe="-._~", encoding="utf-8", errors="strict")


def file_key(
    week_id: int,
    module: str,
    filename: str,
    exercise_id: int,
    submission_id: int,
) -> str:
    key = (
        f"{_positive_safe_id(week_id, 'week id')}/"
        f"{_encoded_path(module, 'module')}/"
        f"{_encoded_path(filename, 'filename')}@"
        f"{_positive_safe_id(exercise_id, 'exercise id')}:"
        f"{_positive_safe_id(submission_id, 'submission id')}"
    )
    if len(key) > MAX_FILE_KEY_CHARS:
        raise ValueError("Invalid file key")
    return key


def file_key_to_artifact_uri(key: str) -> str:
    return key.replace("%", "%25")
