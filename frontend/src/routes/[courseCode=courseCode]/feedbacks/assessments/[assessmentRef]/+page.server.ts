import { error } from '@sveltejs/kit';
import { loadStudentAssessmentDetail } from '$lib/feedback/server/feedback-page.server';

export async function load(event) {
	const { course } = await event.parent();
	if (!course || course.role !== 'STUDENT') error(404, 'Assessment not found');

	return {
		course,
		assessment: await loadStudentAssessmentDetail(course.id, event.params.assessmentRef)
	};
}
