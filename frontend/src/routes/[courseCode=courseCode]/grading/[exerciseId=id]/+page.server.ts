import {
	gradingWorkspaceNavbar,
	loadGradingWorkspace,
	loadGradingWorkspaceRubric
} from '$lib/grading/server/grading-workspace.server';
import { gradingWorkspaceLoadKey } from '$lib/navigation/load-keys';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';
import { gradingWorkspaceNavbarViewModel } from '$lib/navbar/workspace-navbar';
import { courseWorkspaceNavbarBack } from '$lib/navbar/navbar';
import { error } from '@sveltejs/kit';

/** Long enough to cover the queue and week fetches plus the initial student's own grace window,
 *  so a healthy backend server-renders the full workspace; past it the region streams into the
 *  shell skeleton exactly as before. */
const WORKSPACE_SSR_GRACE_MS = 800;

export async function load(event) {
	const cookieNumber = (name: string, fallback: number): number => {
		const value = Number(event.cookies.get(name));
		return Number.isFinite(value) ? value : fallback;
	};
	const { course, aplusUrl, me } = await event.parent();
	const cookieFlag = (name: string): boolean | null => {
		const value = event.cookies.get(name);
		return value === undefined ? null : value !== 'false';
	};
	const layout = {
		columnLeftPercent: cookieNumber('grading-files-percent', 20),
		filesPercent: cookieNumber('grading-library-percent', 35),
		asideWidth: cookieNumber('grading-comments-width', 400),
		rubricOpen: cookieFlag('grading-rubric-open') ?? true,
		libraryOpen: cookieFlag('grading-library-open')
	};
	const exerciseId = Number(event.params.exerciseId);
	const requestedStudent = event.url.searchParams.get('student');
	const requestedStudentId = requestedStudent === null ? null : Number(requestedStudent);
	if (
		requestedStudentId !== null &&
		(!Number.isSafeInteger(requestedStudentId) || requestedStudentId <= 0)
	) {
		error(400, 'Invalid student');
	}
	if (course) event.depends(gradingWorkspaceLoadKey(course.id, exerciseId));
	const rubric = course ? await loadGradingWorkspaceRubric(course.id, exerciseId) : undefined;
	const workspace = settleStreamedRegion(
		loadGradingWorkspace({
			course,
			aplusUrl,
			exerciseId,
			requestedStudentId,
			rubric: rubric ?? undefined,
			layout,
			me
		}),
		{ region: 'grading-workspace', requestId: event.request.headers.get('x-request-id') }
	);
	const workspaceRegion = await prepareStreamedRegion(workspace, {
		kind: 'grace',
		waitMs: WORKSPACE_SSR_GRACE_MS
	});
	const settledWorkspace = workspaceRegion.result?.ok ? workspaceRegion.result.value : null;
	return {
		course,
		layout,
		rubricTitle: rubric?.rubric.title,
		workspaceRegion,
		workspaceNavbar: course
			? settledWorkspace
				? gradingWorkspaceNavbar(settledWorkspace, aplusUrl, requestedStudentId)
				: gradingWorkspaceNavbarViewModel({
						studentState: 'pending',
						studentLabel: '',
						groupCount: 0,
						assessmentStatus: null,
						switchingStudent: false,
						canMovePrevious: false,
						canMoveNext: false,
						submissionArchiveUrl: null,
						submissionAplusUrl: null,
						submissionFeedback: null,
						toolsPending: true
					})
			: undefined,
		navbarBack: course ? courseWorkspaceNavbarBack(course) : undefined,
		hideCourseTabs: true
	};
}
