const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);

export function acceptsRequestOrigin(
	method: string,
	origin: string | null,
	expectedOrigin: string,
	pathname: string,
	contentType: string | null,
	ltiOrigin: string
): boolean {
	if (SAFE_METHODS.has(method) || origin === expectedOrigin) return true;
	return (
		method === 'POST' &&
		pathname === '/lti/launch' &&
		(origin === null || origin === 'null' || origin === ltiOrigin) &&
		contentType?.split(';', 1)[0].trim().toLowerCase() === 'application/x-www-form-urlencoded'
	);
}
