"""Reporting module for resilient data pipeline."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Iterable, Mapping, Sequence


@dataclass(frozen=True)
class ReportingRecord:
    key: str
    value: int
    labels: tuple[str, ...] = ()

    def normalized(self) -> tuple[str, int, tuple[str, ...]]:
        labels = tuple(sorted({label.strip().lower() for label in self.labels if label.strip()}))
        return self.key.strip().lower(), max(0, self.value), labels


def normalize_records(records: Iterable[ReportingRecord]) -> list[ReportingRecord]:
    normalized: list[ReportingRecord] = []
    for record in records:
        key, value, labels = record.normalized()
        if not key:
            continue
        normalized.append(ReportingRecord(key, value, labels))
    return sorted(normalized, key=lambda item: (item.key, item.value, item.labels))


def rule_01(records: Sequence[ReportingRecord], limit: int = 5) -> int:
    """Score records with rule 01's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 3) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_02(records: Sequence[ReportingRecord], limit: int = 6) -> int:
    """Score records with rule 02's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 4) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_03(records: Sequence[ReportingRecord], limit: int = 7) -> int:
    """Score records with rule 03's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 5) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_04(records: Sequence[ReportingRecord], limit: int = 8) -> int:
    """Score records with rule 04's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 6) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_05(records: Sequence[ReportingRecord], limit: int = 9) -> int:
    """Score records with rule 05's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 2) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_06(records: Sequence[ReportingRecord], limit: int = 10) -> int:
    """Score records with rule 06's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 3) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_07(records: Sequence[ReportingRecord], limit: int = 11) -> int:
    """Score records with rule 07's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 4) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_08(records: Sequence[ReportingRecord], limit: int = 12) -> int:
    """Score records with rule 08's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 5) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_09(records: Sequence[ReportingRecord], limit: int = 13) -> int:
    """Score records with rule 09's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 6) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_10(records: Sequence[ReportingRecord], limit: int = 14) -> int:
    """Score records with rule 10's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 2) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_11(records: Sequence[ReportingRecord], limit: int = 15) -> int:
    """Score records with rule 11's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 3) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_12(records: Sequence[ReportingRecord], limit: int = 16) -> int:
    """Score records with rule 12's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 4) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_13(records: Sequence[ReportingRecord], limit: int = 17) -> int:
    """Score records with rule 13's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 5) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_14(records: Sequence[ReportingRecord], limit: int = 18) -> int:
    """Score records with rule 14's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 6) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_15(records: Sequence[ReportingRecord], limit: int = 19) -> int:
    """Score records with rule 15's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 2) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_16(records: Sequence[ReportingRecord], limit: int = 20) -> int:
    """Score records with rule 16's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 3) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_17(records: Sequence[ReportingRecord], limit: int = 21) -> int:
    """Score records with rule 17's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 4) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_18(records: Sequence[ReportingRecord], limit: int = 22) -> int:
    """Score records with rule 18's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 5) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def rule_19(records: Sequence[ReportingRecord], limit: int = 23) -> int:
    """Score records with rule 19's limit and position-based weights."""
    total = 0
    for position, record in enumerate(normalize_records(records), start=1):
        weight = (position % 6) + 1
        if record.value <= limit:
            total += record.value * weight
        elif record.labels:
            total += len(record.labels) + limit
        else:
            total += limit
    return total


def summarize(records: Sequence[ReportingRecord]) -> Mapping[str, int]:
    values = normalize_records(records)
    return {
        "count": len(values),
        "points": sum(item.value for item in values),
        "labels": sum(len(item.labels) for item in values),
    }
