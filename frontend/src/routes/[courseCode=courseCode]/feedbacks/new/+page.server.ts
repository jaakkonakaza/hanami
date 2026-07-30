import { error, redirect } from '@sveltejs/kit';
import { loadNewReviewPage } from '$lib/review/server/review-page.server';
import { reviewWorkspaceLoadKey } from '$lib/navigation/load-keys';

export async function load(event) {
	const result = await loadNewReviewPage(
		await event.parent(),
		event.url.searchParams.get('student')
	);
	if (result.kind === 'student_forbidden') redirect(303, `/${result.course.slug}/feedbacks`);
	if (result.kind === 'not_found') error(404, 'Student not found');
	if (result.data.course) {
		event.depends(reviewWorkspaceLoadKey(result.data.course.id, result.data.studentId));
	}
	return result.data;
}
