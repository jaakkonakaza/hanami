import { requestContext } from '$lib/server/backend';
import type { CourseCatalogCursors } from '../model/course-catalog-page';
import { loadCourseCatalogChunk } from './course-catalog-page.server';

export type CourseCatalogPageInput = {
	cursors: CourseCatalogCursors;
	reset: boolean;
	search: string;
	signedIn: boolean;
};

export const courseCatalogService = {
	load(input: CourseCatalogPageInput) {
		return loadCourseCatalogChunk(requestContext(), input);
	}
};
