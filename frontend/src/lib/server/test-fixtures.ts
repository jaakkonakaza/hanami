import type { Cookies } from '@sveltejs/kit';
import { vi, type Mock } from 'vitest';
import type { FetchContext } from './backend';

type CookieMocks = Cookies & {
	get: Mock<Cookies['get']>;
	getAll: Mock<Cookies['getAll']>;
	set: Mock<Cookies['set']>;
	delete: Mock<Cookies['delete']>;
	serialize: Mock<Cookies['serialize']>;
};

export function testCookies(sessionId?: string): CookieMocks {
	const values = new Map<string, string>();
	if (sessionId !== undefined) values.set('hanami_session', sessionId);
	return {
		get: vi.fn((name) => values.get(name)),
		getAll: vi.fn((name) =>
			[...values]
				.filter(([candidate]) => name === undefined || candidate === name)
				.map(([candidate, value]) => ({ name: candidate, value }))
		),
		set: vi.fn((name, value) => {
			values.set(name, value);
		}),
		delete: vi.fn((name) => {
			values.delete(name);
		}),
		serialize: vi.fn(() => '')
	};
}

export function testFetch(
	handler: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>
): typeof globalThis.fetch {
	return vi.fn(handler);
}

export function testRequestContext(): Pick<FetchContext, 'requestId' | 'signal'> {
	return {
		requestId: 'test-request',
		signal: new AbortController().signal
	};
}

export function testFetchContext(
	handler: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
	sessionId?: string,
	overrides: Partial<FetchContext> = {}
): FetchContext {
	return {
		fetch: testFetch(handler),
		cookies: testCookies(sessionId),
		...testRequestContext(),
		...overrides
	};
}

export function testServerLoadEvent<T>(input: {
	url: URL;
	parent: () => Promise<unknown>;
	params?: Record<string, string>;
	routeId?: string;
	isDataRequest?: boolean;
}): T {
	return {
		cookies: testCookies(),
		depends: vi.fn(),
		fetch: testFetch(
			async () => new Response('{}', { headers: { 'content-type': 'application/json' } })
		),
		getClientAddress: () => '127.0.0.1',
		isDataRequest: input.isDataRequest ?? false,
		isRemoteRequest: false,
		isSubRequest: false,
		locals: { me: null, userPreferences: null },
		params: input.params ?? {},
		parent: input.parent,
		platform: undefined,
		request: new Request(input.url),
		route: { id: input.routeId ?? null },
		setHeaders: vi.fn(),
		tracing: { enabled: false, root: {}, current: {} },
		untrack: (callback: () => unknown) => callback(),
		url: input.url
	} as T;
}
