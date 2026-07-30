/**
 * Top-level routes reachable without signing in. Kept in one place so the
 * server-side LTI-bounce guard and the client-side TokenGate agree on which
 * pages a signed-out visitor may see.
 */
const PUBLIC_PATHS = new Set(['/', '/privacy']);

export function isPublicPath(pathname: string): boolean {
	return PUBLIC_PATHS.has(pathname);
}
