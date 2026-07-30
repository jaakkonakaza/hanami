export type StreamedRegion<T> = { ok: true; value: T } | { ok: false; requestId?: string };
export type StreamedRegionSource<T> =
	| { result: StreamedRegion<T>; promise: null }
	| { result: null; promise: Promise<StreamedRegion<T>> };

export type StreamPolicy =
	| { kind: 'critical' }
	| { kind: 'grace'; waitMs?: number }
	| { kind: 'stream' };

export async function settleStreamedRegion<T>(
	promise: Promise<T>,
	context?: { region: string; requestId?: string | null }
): Promise<StreamedRegion<T>> {
	try {
		return { ok: true, value: await promise };
	} catch (error) {
		if (isCancellation(error)) throw error;
		logStreamFailure(context?.region ?? 'unknown', error, context?.requestId);
		return { ok: false, ...(context?.requestId ? { requestId: context.requestId } : {}) };
	}
}

export async function resolveStreamedRegionWithin<T>(
	promise: Promise<StreamedRegion<T>>,
	timeoutMs: number
): Promise<StreamedRegion<T> | undefined> {
	let timeout: ReturnType<typeof setTimeout> | undefined;
	const deadline = new Promise<undefined>((resolve) => {
		timeout = setTimeout(() => resolve(undefined), timeoutMs);
	});
	try {
		return await Promise.race([promise, deadline]);
	} finally {
		clearTimeout(timeout);
	}
}

export async function prepareStreamedRegion<T>(
	promise: Promise<StreamedRegion<T>>,
	policy: StreamPolicy
): Promise<StreamedRegionSource<T>> {
	if (policy.kind === 'stream') return { result: null, promise };
	const result =
		policy.kind === 'critical'
			? await promise
			: await resolveStreamedRegionWithin(promise, policy.waitMs ?? 200);
	return result === undefined ? { result: null, promise } : { result, promise: null };
}

/** A source that already holds its value, for fallbacks and fixtures. */
export function streamedRegionOf<T>(value: T): StreamedRegionSource<T> {
	return { result: { ok: true, value }, promise: null };
}

/** The source's eventual outcome, whichever branch it is on. */
export function streamedRegionOutcome<T>(
	source: StreamedRegionSource<T>
): Promise<StreamedRegion<T>> {
	return source.result ? Promise.resolve(source.result) : source.promise;
}

function logStreamFailure(region: string, error: unknown, requestId?: string | null): void {
	if (isCancellation(error)) return;
	console.error('Streamed region failed', { region, requestId: requestId ?? undefined, error });
}

function isCancellation(error: unknown): boolean {
	return (
		error instanceof Error &&
		(error.name === 'AbortError' ||
			/aborted|connection (?:closed|reset)|ECONNRESET|UND_ERR_ABORTED/i.test(error.message))
	);
}
