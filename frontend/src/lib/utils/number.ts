import { getLocale } from '$lib/paraglide/runtime';

export function formatNumber(value: number, locale: string = getLocale()): string {
	return new Intl.NumberFormat(locale).format(value);
}

export function parseOptionalInteger(value: string): number | null {
	if (value === '') return null;
	const parsed = Number(value);
	return Number.isFinite(parsed) ? Math.round(parsed) : null;
}

/** Parses a points field and clamps it into the range the backend accepts for it. */
export function parseOptionalPoints(value: string, max: number): number | null {
	const parsed = parseOptionalInteger(value);
	return parsed === null ? null : Math.min(Math.max(parsed, 0), max);
}

export function roundOptionalNumber(value: number | null | undefined): number | null {
	return value === null || value === undefined ? null : Math.round(value);
}
