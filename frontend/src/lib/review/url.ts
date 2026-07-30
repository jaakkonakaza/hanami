/**
 * Search params owned by the review page. `null` deletes the param, an absent
 * key leaves it untouched.
 */
export type ReviewUrlPatch = {
	file?: string | null;
	mode?: string | null;
};

/**
 * Merges `?file` and `?mode` changes into the current review URL while keeping
 * unrelated parameters and the hash. Shallow-routing callers must pass the
 * current `page.state` to `replaceState` or `pushState`. Returns a relative URL.
 */
export function reviewUrl(current: URL | string, patch: ReviewUrlPatch): string {
	// The base only matters for relative string inputs and never leaks into the
	// returned relative URL.
	const url =
		typeof current === 'string'
			? new URL(current, 'http://internal.invalid')
			: new URL(current.href);
	for (const name of ['file', 'mode'] as const) {
		if (!(name in patch)) continue;
		const value = patch[name];
		if (value === undefined) continue;
		if (value === null) url.searchParams.delete(name);
		else url.searchParams.set(name, String(value));
	}
	return `${url.pathname}${url.search}${url.hash}`;
}
