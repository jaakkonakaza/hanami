import { error } from '@sveltejs/kit';
import { requestContextFromEvent } from '$lib/server/backend';
import { codeQuestionPageData } from '$lib/code-questions/server/code-question-page.server';
import { GENERATED_ID_PATTERN } from '$lib/utils/generated-id';

export async function load(event) {
	const { course, aplusUrl } = await event.parent();
	if (!course) error(404, 'Course not found');
	if (!GENERATED_ID_PATTERN.test(event.params.requestId)) error(404, 'Question not found');
	const question = await codeQuestionPageData(
		requestContextFromEvent(event),
		course.id,
		event.params.requestId
	);
	return {
		course,
		aplusUrl,
		filePanePercent: cookieNumber(event.cookies.get('code-question-files-percent'), 22),
		commentRailWidth: cookieNumber(event.cookies.get('code-question-comments-width'), 400),
		...question,
		workspaceNavbar: {
			kind: 'code-question' as const
		}
	};
}

function cookieNumber(value: string | undefined, fallback: number): number {
	const parsed = Number(value);
	return Number.isFinite(parsed) ? parsed : fallback;
}
