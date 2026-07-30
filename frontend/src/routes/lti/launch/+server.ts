import type { RequestHandler } from '@sveltejs/kit';
import { handleLtiLaunch } from '$lib/auth/signin.server';

export const POST: RequestHandler = (event) => handleLtiLaunch(event);
