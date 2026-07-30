import { createClient as createGeneratedClient, type Client } from './generated/backend-api/client';
import {
	backendFetch,
	backendServiceFetch,
	BackendRequestError,
	parseBackendErrorBody,
	type FetchContext
} from './backend';
import type { RequestFailure } from '$lib/http/request-failure';
import { safeRequestId } from '$lib/http/request-id';

const GENERATED_FRONTEND_PREFIX = '/internal/frontend';

function generatedOperationPath(request: Request): string {
	const url = new URL(request.url);
	if (!url.pathname.startsWith(`${GENERATED_FRONTEND_PREFIX}/`)) {
		throw new TypeError('Generated operation is outside the frontend API boundary');
	}
	return url.pathname.slice(GENERATED_FRONTEND_PREFIX.length) + url.search;
}

export const backendErrorBody = parseBackendErrorBody;

export function backendResponseError(value: unknown, response: Response): BackendRequestError {
	const { status, ...body } = backendFailure(value, response);
	return new BackendRequestError(status, body);
}

export function backendFailure(value: unknown, response: Response): RequestFailure {
	if (response.ok) {
		return {
			status: 502,
			code: 'invalid_backend_response',
			requestId: safeRequestId(response.headers.get('x-request-id'))
		};
	}
	return {
		status: response.status,
		...backendErrorBody(value, response.status, response.headers.get('x-request-id') ?? undefined)
	};
}

export function validateBackendData<T>(response: Response, validate: () => T): T {
	try {
		return validate();
	} catch (error) {
		if (error instanceof BackendRequestError) throw error;
		throw new BackendRequestError(502, {
			code: 'invalid_backend_response',
			requestId: safeRequestId(response.headers.get('x-request-id'))
		});
	}
}

type BackendOperationResult = {
	error?: unknown;
	response?: Response;
};

type CompletedBackendOperation<T extends BackendOperationResult> = T extends BackendOperationResult
	? Omit<T, 'response'> & { response: Response }
	: never;

export async function backendOperation<T extends BackendOperationResult>(
	operation: Promise<T>
): Promise<CompletedBackendOperation<T>> {
	const result = await operation;
	if (!result.response) {
		if (result.error !== undefined) throw result.error;
		throw new BackendRequestError(502, { code: 'invalid_backend_response' });
	}
	return { ...result, response: result.response } as CompletedBackendOperation<T>;
}

export function createBackendClient(context: FetchContext) {
	const explicitlySignaledRequests = new WeakSet<Request>();
	const client = createGeneratedClient({
		baseUrl: 'http://hanami.internal',
		fetch: async (input: RequestInfo | URL, init?: RequestInit) => {
			const request =
				input instanceof Request && init === undefined ? input : new Request(input, init);
			const path = generatedOperationPath(request);
			return backendFetch(context, path, {
				method: request.method,
				headers: request.headers,
				body: request.body,
				...(explicitlySignaledRequests.has(request)
					? { signal: requestSignal(context.signal, request.signal) }
					: {})
			});
		}
	});
	trackExplicitOperationSignals(client, explicitlySignaledRequests);
	propagateTransportErrors(client);
	return client;
}

export function createBackendStreamingClient(context: FetchContext) {
	const client = createGeneratedClient({
		baseUrl: 'http://hanami.internal',
		fetch: async (input: RequestInfo | URL, init?: RequestInit) => {
			const request =
				input instanceof Request && init === undefined ? input : new Request(input, init);
			return backendFetch(context, generatedOperationPath(request), {
				method: request.method,
				headers: request.headers,
				body: request.body,
				signal: requestSignal(context.signal, request.signal),
				streamResponse: true
			});
		}
	});
	propagateTransportErrors(client);
	return client;
}

export async function backendEventStream(
	context: FetchContext,
	path: string,
	timeoutMs: number
): Promise<Response> {
	const response = await backendFetch(context, path, {
		headers: { Accept: 'text/event-stream' },
		streamResponse: true,
		timeoutMs
	});
	if (!response.ok) return response;
	const contentType = response.headers.get('content-type')?.split(';', 1)[0].trim().toLowerCase();
	if (response.status !== 200 || !response.body || contentType !== 'text/event-stream') {
		await response.body?.cancel().catch(() => undefined);
		throw new BackendRequestError(502, {
			code: 'invalid_backend_response',
			requestId: safeRequestId(response.headers.get('x-request-id'))
		});
	}
	return response;
}

export function createBackendServiceClient(
	context: Pick<FetchContext, 'fetch' | 'requestId' | 'signal'>
) {
	const client = createGeneratedClient({
		baseUrl: 'http://hanami.internal',
		fetch: async (input: RequestInfo | URL, init?: RequestInit) => {
			const request =
				input instanceof Request && init === undefined ? input : new Request(input, init);
			return backendServiceFetch(context, generatedOperationPath(request), {
				method: request.method,
				headers: request.headers,
				body: request.body,
				signal: requestSignal(context.signal, request.signal)
			});
		}
	});
	propagateTransportErrors(client);
	return client;
}

function propagateTransportErrors(client: Client): void {
	client.interceptors.error.use((error, response) => {
		if (!response) throw error;
		if (response.ok) {
			throw new BackendRequestError(502, {
				code: 'invalid_backend_response',
				requestId: safeRequestId(response.headers.get('x-request-id'))
			});
		}
		return error;
	});
}

function trackExplicitOperationSignals(client: Client, requests: WeakSet<Request>): void {
	client.interceptors.request.use((request, options) => {
		if (options.signal) requests.add(request);
		return request;
	});
}

function requestSignal(
	contextSignal: AbortSignal | null | undefined,
	operationSignal: AbortSignal
): AbortSignal {
	return contextSignal && contextSignal !== operationSignal
		? AbortSignal.any([contextSignal, operationSignal])
		: operationSignal;
}
