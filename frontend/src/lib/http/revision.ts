const POSITIVE_INTEGER = /^[1-9]\d*$/;
const STRONG_NUMERIC_ETAG = /^"([1-9]\d*)"$/;

export function parsePositiveRevision(value: string | null): number | null {
	if (value === null || !POSITIVE_INTEGER.test(value)) return null;
	const revision = Number(value);
	return Number.isSafeInteger(revision) ? revision : null;
}

export function parseStrongRevisionEtag(value: string | null): number | null {
	const match = value?.match(STRONG_NUMERIC_ETAG);
	return match ? parsePositiveRevision(match[1]) : null;
}
