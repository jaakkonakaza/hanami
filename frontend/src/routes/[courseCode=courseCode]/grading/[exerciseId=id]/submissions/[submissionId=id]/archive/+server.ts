import type { RequestHandler } from './$types';
import { getSubmissionArchive } from '$lib/submissions/server/archive-route.server';

export const GET: RequestHandler = getSubmissionArchive;
