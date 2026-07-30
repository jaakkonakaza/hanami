import { deLocalizeUrl } from '$lib/paraglide/runtime';
import type { HandleClientError } from '@sveltejs/kit';

export const reroute = (request) => deLocalizeUrl(request.url).pathname;

export const handleError: HandleClientError = ({ error }) => {
	const requestId = crypto.randomUUID();
	console.error('Client rendering failed', { requestId, error });
	return { message: 'The page could not be rendered', requestId };
};
