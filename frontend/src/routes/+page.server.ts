import { loadCourseCatalog } from '$lib/course/server/course-catalog-page.server';
import { courseCatalogLoadKey } from '$lib/navigation/load-keys';
import { requestContextFromEvent } from '$lib/server/backend';

export async function load(event) {
	event.depends(courseCatalogLoadKey);
	return await loadCourseCatalog(requestContextFromEvent(event));
}
