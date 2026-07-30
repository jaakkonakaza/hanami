export function pageTitle(...parts: (string | null | undefined)[]): string {
	return [...parts, 'Hanami'].filter(Boolean).join(' · ');
}
