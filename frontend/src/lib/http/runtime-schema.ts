import * as v from 'valibot';

export const positiveSafeIntegerSchema = v.pipe(v.number(), v.safeInteger(), v.minValue(1));
export const nonNegativeSafeIntegerSchema = v.pipe(v.number(), v.safeInteger(), v.minValue(0));

export const absoluteHttpUrlSchema = v.pipe(
	v.string(),
	v.url(),
	v.check(isAbsoluteHttpUrl, 'must be an absolute HTTP(S) URL without user information')
);

export const httpOriginSchema = v.pipe(
	absoluteHttpUrlSchema,
	v.check(isHttpOrigin, 'must be an HTTP(S) origin')
);

function isAbsoluteHttpUrl(value: string): boolean {
	try {
		const url = new URL(value);
		return (
			(url.protocol === 'http:' || url.protocol === 'https:') &&
			Boolean(url.hostname) &&
			!url.username &&
			!url.password
		);
	} catch {
		return false;
	}
}

function isHttpOrigin(value: string): boolean {
	try {
		const url = new URL(value);
		return url.pathname === '/' && !url.search && !url.hash;
	} catch {
		return false;
	}
}
