import type { GradingQueue } from '$lib/grading/queue';
import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
import { startGradingSubmissionsPage } from '$lib/grading/server/grading-submissions-page.server';
import { detachedRequestContextFromEvent } from '$lib/server/backend';
import { gradingQueueLoadKey } from '$lib/navigation/load-keys';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';
import { canEditGradingQueue } from '$lib/auth/course-role';
import { gradingSubmissionsNavbarViewModel } from '$lib/navbar/workspace-navbar';

export async function load(event) {
	const { course } = await event.parent();
	if (!course) {
		return {
			course: null,
			lang: 'en',
			exerciseOptions: [],
			staff: [] as ConfiguredGraderView[],
			exerciseId: null as number | null,
			rubricMaxPoints: null as number | null,
			queue: null as GradingQueue | null,
			submissionsRegion: undefined,
			workspaceNavbar: undefined
		};
	}
	event.depends(gradingQueueLoadKey(course.id));

	const exerciseParam = event.url.searchParams.get('exercise');
	const parsedExerciseId =
		exerciseParam !== null && /^\d+$/.test(exerciseParam) ? Number(exerciseParam) : null;
	const requestedExerciseId =
		parsedExerciseId !== null && Number.isSafeInteger(parsedExerciseId) && parsedExerciseId > 0
			? parsedExerciseId
			: null;
	const pending = startGradingSubmissionsPage(
		detachedRequestContextFromEvent(event),
		course,
		requestedExerciseId
	);
	const submissions = settleStreamedRegion(pending.page, {
		region: 'grading-queue',
		requestId: event.request.headers.get('x-request-id')
	});
	const submissionsRegion = await prepareStreamedRegion(submissions, { kind: 'stream' });
	return {
		course,
		submissionsRegion,
		workspaceNavbar: gradingSubmissionsNavbarViewModel({
			slug: course.slug,
			exerciseId: requestedExerciseId,
			readyCount: null,
			options: [],
			autoAssignDisabled: true,
			sendDisabled: true,
			sendingAll: false,
			readOnly: !canEditGradingQueue(course)
		})
	};
}
