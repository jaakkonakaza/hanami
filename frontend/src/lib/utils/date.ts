import { PUBLIC_TIME_ZONE } from '$app/env/public';
import { getLocale } from '$lib/paraglide/runtime';

export const APP_TIME_ZONE = PUBLIC_TIME_ZONE;

export function formatDateValue(
	value: string | number | Date,
	options: Intl.DateTimeFormatOptions,
	locale: string = getLocale()
): string {
	const date = value instanceof Date ? value : new Date(value);
	if (Number.isNaN(date.getTime())) return typeof value === 'string' ? value : '';
	return new Intl.DateTimeFormat(locale, { ...options, timeZone: APP_TIME_ZONE }).format(date);
}

export function formatDay(millis: number): string {
	return formatDateValue(millis, {
		year: 'numeric',
		month: 'short',
		day: 'numeric'
	});
}

export function formatDateTime(iso: string): string {
	return formatDateValue(iso, {
		dateStyle: 'medium',
		timeStyle: 'short'
	});
}

export function formatFullDateTime(value: string, locale: string = getLocale()): string {
	return formatDateValue(
		value,
		{
			year: 'numeric',
			month: 'numeric',
			day: 'numeric',
			hour: 'numeric',
			minute: 'numeric',
			second: 'numeric'
		},
		locale
	);
}
