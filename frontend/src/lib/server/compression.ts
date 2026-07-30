const COMPRESSIBLE_CONTENT_TYPES = [
	'text/',
	'application/json',
	'application/javascript',
	'application/xml',
	'application/problem+json',
	'image/svg+xml'
];

function appendVary(headers: Headers, value: string): void {
	const values = new Set(
		(headers.get('vary') ?? '')
			.split(',')
			.map((item) => item.trim())
			.filter(Boolean)
	);
	values.add(value);
	headers.set('vary', [...values].join(', '));
}

function acceptsGzip(request: Request): boolean {
	let gzipQuality: number | null = null;
	let wildcardQuality: number | null = null;
	for (const entry of (request.headers.get('accept-encoding') ?? '').split(',')) {
		const [rawEncoding, ...parameters] = entry.split(';').map((value) => value.trim());
		const encoding = rawEncoding.toLowerCase();
		if (encoding !== 'gzip' && encoding !== '*') continue;
		const qualityParameter = parameters.find((parameter) => /^q\s*=/i.test(parameter));
		const quality = qualityParameter
			? Number(qualityParameter.slice(qualityParameter.indexOf('=') + 1).trim())
			: 1;
		const acceptedQuality = Number.isFinite(quality) && quality >= 0 && quality <= 1 ? quality : 0;
		if (encoding === 'gzip') gzipQuality = acceptedQuality;
		else wildcardQuality = acceptedQuality;
	}
	return (gzipQuality ?? wildcardQuality ?? 0) > 0;
}

export function compressResponse(request: Request, response: Response): Response {
	if (
		request.method === 'HEAD' ||
		!response.body ||
		response.status === 204 ||
		response.status === 206 ||
		response.status === 304 ||
		response.headers.has('content-encoding') ||
		response.headers.has('content-range') ||
		response.headers.get('x-sveltekit-page') === 'true' ||
		response.headers.get('cache-control')?.includes('no-transform')
	) {
		return response;
	}
	const contentType = response.headers.get('content-type')?.toLowerCase() ?? '';
	if (!COMPRESSIBLE_CONTENT_TYPES.some((type) => contentType.startsWith(type))) return response;
	const contentLengthHeader = response.headers.get('content-length');
	const contentLength = contentLengthHeader === null ? null : Number(contentLengthHeader);
	if (contentLength !== null && Number.isFinite(contentLength) && contentLength < 1024) {
		return response;
	}

	const headers = new Headers(response.headers);
	appendVary(headers, 'Accept-Encoding');
	if (!acceptsGzip(request)) {
		return new Response(response.body, {
			status: response.status,
			statusText: response.statusText,
			headers
		});
	}
	headers.delete('content-length');
	headers.set('content-encoding', 'gzip');
	return new Response(response.body.pipeThrough(new CompressionStream('gzip')), {
		status: response.status,
		statusText: response.statusText,
		headers
	});
}
