import type { Handle } from '@sveltejs/kit';
import { acceptsRequestOrigin } from './request-origin-policy';

export function sameOriginHandler(ltiOrigin: string): Handle {
	return ({ event, resolve }) => {
		if (
			!acceptsRequestOrigin(
				event.request.method,
				event.request.headers.get('origin'),
				event.url.origin,
				event.url.pathname,
				event.request.headers.get('content-type'),
				ltiOrigin
			)
		) {
			return new Response('Cross-site request forbidden', {
				status: 403,
				headers: { 'Content-Type': 'text/plain; charset=utf-8' }
			});
		}
		return resolve(event);
	};
}
