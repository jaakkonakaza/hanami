import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
import type {
	AssignmentOverviewPage,
	GradingOverviewSnapshot,
	OverviewExerciseCatalogEntry
} from '$lib/grading/overview';
import { loadGradingOverview } from '$lib/grading/server/grading-overview.server';
import { requestContextFromEvent } from '$lib/server/backend';
import { gradingOverviewLoadKey } from '$lib/navigation/load-keys';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';

export async function load(event) {
	const { course } = await event.parent();
	if (!course) {
		return {
			course: null,
			catalog: [] as OverviewExerciseCatalogEntry[],
			assigned: {
				items: [],
				total: 0,
				previousCursor: null,
				nextCursor: null
			} as AssignmentOverviewPage,
			overview: {
				summary: { assigned: 0, notStarted: 0, draft: 0, ready: 0, sent: 0 },
				exercises: [],
				workloads: []
			} as GradingOverviewSnapshot,
			staff: [] as ConfiguredGraderView[]
		};
	}
	event.depends(gradingOverviewLoadKey(course.id));
	const overview = settleStreamedRegion(
		loadGradingOverview(requestContextFromEvent(event), course),
		{ region: 'grading-overview', requestId: event.request.headers.get('x-request-id') }
	);
	const overviewRegion = await prepareStreamedRegion(overview, { kind: 'stream' });
	return { course, overviewRegion };
}
