import { userPreferencesSchema } from '$lib/settings/preferences';
import type { Session } from '$lib/auth/session';
import { BackendRequestError, InvalidSessionError, type FetchContext } from '$lib/server/backend';
import {
	backendErrorBody,
	backendOperation,
	backendResponseError,
	createBackendClient,
	createBackendServiceClient,
	validateBackendData
} from '$lib/server/backend-client';
import * as v from 'valibot';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { safeRequestId } from '$lib/http/request-id';
import {
	deleteSession,
	getSession as getSessionOperation,
	postSessions
} from '$lib/server/generated/backend-api';

const sessionResponseSchema = v.object({
	userId: positiveSafeIntegerSchema,
	username: v.string(),
	fullName: v.nullable(v.string()),
	email: v.nullable(v.string()),
	preferences: userPreferencesSchema
});

const createdSessionSchema = v.object({
	sessionId: v.pipe(v.string(), v.regex(/^[A-Za-z0-9_-]{43}$/)),
	expiresAtMillis: positiveSafeIntegerSchema
});

const MAX_SESSION_LIFETIME_MS = 366 * 24 * 60 * 60 * 1000;

export async function createFrontendSession(
	ctx: Pick<FetchContext, 'fetch' | 'cookies' | 'requestId' | 'signal'>,
	token: string
): Promise<{ sessionId: string; expiresAtMillis: number }> {
	const { data, error, response } = await backendOperation(
		postSessions({
			client: createBackendServiceClient(ctx),
			body: {
				token,
				replacedSessionId: ctx.cookies.get('hanami_session') ?? null
			}
		})
	);
	if (!data) {
		throw new BackendRequestError(
			response.status,
			backendErrorBody(error, response.status, response.headers.get('x-request-id') ?? undefined)
		);
	}
	const parsed = v.safeParse(createdSessionSchema, data);
	if (
		!parsed.success ||
		parsed.output.expiresAtMillis <= Date.now() ||
		parsed.output.expiresAtMillis > Date.now() + MAX_SESSION_LIFETIME_MS
	) {
		throw new BackendRequestError(502, {
			code: 'invalid_backend_response',
			requestId: safeRequestId(response.headers.get('x-request-id'))
		});
	}
	return parsed.output;
}

export async function getSession(ctx: FetchContext): Promise<Session | null> {
	let result;
	try {
		result = await backendOperation(getSessionOperation({ client: createBackendClient(ctx) }));
	} catch (error) {
		if (error instanceof InvalidSessionError) return null;
		throw error;
	}
	const { data, error, response } = result;
	if (!data) {
		throw backendResponseError(error, response);
	}
	const { preferences, ...me } = validateBackendData(response, () =>
		v.parse(sessionResponseSchema, data)
	);
	return { me, preferences };
}

export async function revokeSession(ctx: FetchContext): Promise<void> {
	const { error, response } = await backendOperation(
		deleteSession({ client: createBackendClient(ctx) })
	);
	if (!response.ok) throw backendResponseError(error, response);
}
