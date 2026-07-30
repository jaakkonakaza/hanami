"""Raw-source helpers for deterministic annotation fixtures."""

from __future__ import annotations


def normalized_lines(source: str) -> list[str]:
    return source.replace("\r\n", "\n").replace("\r", "\n").split("\n")


def utf16_length(value: str) -> int:
    return len(value.encode("utf-16-le", errors="surrogatepass")) // 2


def utf16_slice(
    value: str,
    start: int = 0,
    end: int | None = None,
) -> str:
    encoded = value.encode("utf-16-le", errors="surrogatepass")
    return encoded[start * 2 : None if end is None else end * 2].decode(
        "utf-16-le",
        errors="surrogatepass",
    )


def selected_text(source: str, region: dict[str, int]) -> str:
    lines = normalized_lines(source)
    start_line = region["startLine"]
    end_line = region.get("endLine", start_line)
    if start_line < 1 or end_line < start_line or end_line > len(lines):
        raise ValueError("annotation region is outside its source")
    selected = lines[start_line - 1 : end_line]
    start_column = region.get("startColumn", 1)
    end_column = region.get("endColumn", utf16_length(selected[-1]) + 1)
    if (
        start_column < 1
        or start_column > utf16_length(selected[0]) + 1
        or end_column < 1
        or end_column > utf16_length(selected[-1]) + 1
        or (
            len(selected) == 1
            and "endColumn" in region
            and end_column <= start_column
        )
    ):
        raise ValueError("annotation columns are outside their source")
    selected[0] = utf16_slice(selected[0], start_column - 1)
    selected[-1] = utf16_slice(
        selected[-1],
        end=end_column - (start_column if len(selected) == 1 else 1),
    )
    return "\n".join(selected)


def relocate_region(
    source: str,
    selection: str,
    expected: dict[str, int],
    anchor: dict[str, str] | None = None,
) -> dict[str, int]:
    if not selection:
        raise ValueError("cannot relocate an empty source selection")
    normalized = source.replace("\r\n", "\n").replace("\r", "\n")
    offsets = []
    offset = normalized.find(selection)
    while offset >= 0:
        offsets.append(offset)
        offset = normalized.find(selection, offset + 1)
    if not offsets:
        raise ValueError("annotated source selection does not exist in the submission")

    if anchor is not None:
        lines = normalized_lines(normalized)

        def unique_line_index(text: str) -> int:
            matches = [index for index, line in enumerate(lines) if line == text]
            if len(matches) != 1:
                raise ValueError("source relocation anchor is missing or ambiguous")
            return matches[0]

        before_line = unique_line_index(anchor["before"])
        after_line = (
            unique_line_index(anchor["after"]) if anchor.get("after") is not None else None
        )
        line_offsets = []
        offset = 0
        for line in lines:
            line_offsets.append(offset)
            offset += len(line) + 1
        lower_bound = line_offsets[before_line]
        upper_bound = line_offsets[after_line] if after_line is not None else len(normalized)
        offsets = [
            candidate
            for candidate in offsets
            if lower_bound <= candidate < upper_bound
        ]
    if len(offsets) != 1:
        raise ValueError("annotated source selection remains ambiguous")

    def position(candidate: int) -> tuple[int, int]:
        line = normalized.count("\n", 0, candidate) + 1
        previous_newline = normalized.rfind("\n", 0, candidate)
        return line, utf16_length(normalized[previous_newline + 1 : candidate]) + 1

    start_offset = offsets[0]
    start_line, start_column = position(start_offset)
    selected_lines = selection.split("\n")
    end_line = start_line + len(selected_lines) - 1
    end_column = (
        start_column + utf16_length(selected_lines[-1])
        if len(selected_lines) == 1
        else utf16_length(selected_lines[-1]) + 1
    )
    actual_lines = normalized_lines(normalized)

    relocated: dict[str, int] = {"startLine": start_line}
    if "startColumn" in expected or start_column != 1:
        relocated["startColumn"] = start_column
    if "endLine" in expected or end_line != start_line:
        relocated["endLine"] = end_line
    if (
        "endColumn" in expected
        or end_column != utf16_length(actual_lines[end_line - 1]) + 1
    ):
        relocated["endColumn"] = end_column
    return relocated


def capture_source_excerpt(
    source: str,
    region: dict[str, int],
    source_language: str | None,
    max_lines: int = 5,
    max_chars: int = 240,
) -> dict[str, object]:
    selected_text(source, region)
    lines = normalized_lines(source)
    start = region["startLine"] - 1
    end = region.get("endLine", region["startLine"]) - 1
    if start < 0 or end < start or end >= len(lines):
        raise ValueError("annotation region is outside its source")

    def excerpt_length(first: int, last: int) -> int:
        return sum(utf16_length(line) for line in lines[first : last + 1]) + max(
            0, last - first
        )

    before_blocked = False
    after_blocked = False
    take_before = True
    while end - start + 1 < max_lines and not (before_blocked and after_blocked):
        if take_before:
            if before_blocked:
                take_before = False
                continue
            if start == 0 or excerpt_length(start - 1, end) > max_chars:
                before_blocked = True
            else:
                start -= 1
        else:
            if after_blocked:
                take_before = True
                continue
            if end == len(lines) - 1 or excerpt_length(start, end + 1) > max_chars:
                after_blocked = True
            else:
                end += 1
        take_before = not take_before

    text = "\n".join(lines[start : end + 1])
    if not text or utf16_length(text) > 100_000 or end - start + 1 > 10_000:
        raise ValueError("source excerpt exceeds its defensive storage limits")
    excerpt: dict[str, object] = {"firstLine": start + 1, "text": text}
    if source_language:
        excerpt["sourceLanguage"] = source_language
    if start > 0:
        excerpt["truncatedBefore"] = True
    if end < len(lines) - 1:
        excerpt["truncatedAfter"] = True
    return excerpt
