export function rebaseAplusUrl(baseUrl: string, url: string): string {
	try {
		const base = baseUrl ? new URL(baseUrl) : null;
		const parsed = base ? new URL(url, base) : new URL(url);
		if (!['http:', 'https:'].includes(parsed.protocol)) return '';
		if (!base) return parsed.toString();
		if (!['http:', 'https:'].includes(base.protocol)) return '';
		return new URL(`${parsed.pathname}${parsed.search}${parsed.hash}`, base).toString();
	} catch {
		return '';
	}
}
