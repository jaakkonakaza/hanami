import { error } from '@sveltejs/kit';
import { requestContextFromEvent } from '$lib/server/backend';
import { codeQuestionService } from '$lib/code-questions/server/code-question-service.server';
import { codeQuestionListLoadKey } from '$lib/navigation/load-keys';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';

export async function load(event) {
	const { course, aplusUrl } = await event.parent();
	if (!course) error(404, 'Course not found');
	event.depends(codeQuestionListLoadKey(course.id));
	const list = settleStreamedRegion(
		codeQuestionService.list(requestContextFromEvent(event), course.id, course.role !== 'STUDENT'),
		{ region: 'code-question-list', requestId: event.request.headers.get('x-request-id') }
	);
	return {
		course,
		aplusUrl,
		listRegion: await prepareStreamedRegion(list, { kind: 'stream' })
	};
}
