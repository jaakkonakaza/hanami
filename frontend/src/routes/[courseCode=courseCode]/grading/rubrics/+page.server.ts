import { loadRubricListPage } from '$lib/grading/server/rubric-page.server';
import { rubricListLoadKey } from '$lib/navigation/load-keys';
import { requestContextFromEvent } from '$lib/server/backend';

export async function load(event) {
	const { course } = await event.parent();
	if (!course) {
		return {
			course: null,
			rubrics: [],
			exercises: []
		};
	}
	event.depends(rubricListLoadKey(course.id));
	return await loadRubricListPage(requestContextFromEvent(event), course);
}
