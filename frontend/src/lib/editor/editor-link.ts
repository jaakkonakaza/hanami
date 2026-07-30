const SUPPORTED_PROTOCOLS = new Set(['http:', 'https:', 'mailto:']);

export function normalizeEditorLink(value: string): string | null {
	const candidate = value.trim();
	if (!candidate) return null;
	const withProtocol = /^[a-z][a-z\d+.-]*:/i.test(candidate) ? candidate : `https://${candidate}`;
	try {
		const url = new URL(withProtocol);
		if (!SUPPORTED_PROTOCOLS.has(url.protocol)) return null;
		if (url.username || url.password) return null;
		if (url.protocol === 'mailto:' && !url.pathname.includes('@')) return null;
		return url.toString();
	} catch {
		return null;
	}
}
