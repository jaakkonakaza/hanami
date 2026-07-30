import { error } from '@sveltejs/kit';
import { loadExistingReviewPage } from '$lib/review/server/review-page.server';
import { reviewWorkspaceLoadKey } from '$lib/navigation/load-keys';
import { GENERATED_ID_PATTERN } from '$lib/utils/generated-id';

export async function load(event) {
	if (!GENERATED_ID_PATTERN.test(event.params.documentId)) error(404, 'Document not found');
	const result = await loadExistingReviewPage(await event.parent(), event.params.documentId);
	if (result.kind === 'not_found') error(404, 'Document not found');
	if (result.data.course) {
		event.depends(reviewWorkspaceLoadKey(result.data.course.id, result.data.studentId));
	}
	return result.data;
}
