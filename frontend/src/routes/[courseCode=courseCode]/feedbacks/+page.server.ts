import { loadFeedbackPage } from '$lib/feedback/server/feedback-page.server';
import { feedbackListLoadKey } from '$lib/navigation/load-keys';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';

export async function load(event) {
	const { course, me, aplusUrl, preferences } = await event.parent();
	if (course) event.depends(feedbackListLoadKey(course.id));
	const rawStudentId = event.url.searchParams.get('student');
	const parsedStudentId =
		rawStudentId && /^[1-9]\d*$/.test(rawStudentId) ? Number(rawStudentId) : null;
	const staffStudentId =
		parsedStudentId !== null && Number.isSafeInteger(parsedStudentId) ? parsedStudentId : null;
	const data = await loadFeedbackPage({
		course,
		userId: me?.userId,
		preferences,
		requestedTags: event.url.searchParams.has('tag')
			? event.url.searchParams.getAll('tag')
			: undefined,
		aplusUrl,
		assessmentCursor: event.url.searchParams.get('assessmentCursor'),
		documentCursor: event.url.searchParams.get('documentCursor'),
		staffStudentId
	});
	const { staff: staffPromise, student: studentPromise, ...pageData } = data;
	const staff = staffPromise
		? settleStreamedRegion(staffPromise, {
				region: 'feedback-list',
				requestId: event.request.headers.get('x-request-id')
			})
		: null;
	const staffRegion = staff ? await prepareStreamedRegion(staff, { kind: 'stream' }) : null;
	const student = studentPromise
		? settleStreamedRegion(studentPromise, {
				region: 'student-feedback',
				requestId: event.request.headers.get('x-request-id')
			})
		: null;
	const studentRegion = student ? await prepareStreamedRegion(student, { kind: 'stream' }) : null;
	return {
		...pageData,
		staffRegion,
		studentRegion,
		workspaceNavbar:
			course && course.role !== 'STUDENT'
				? {
						kind: 'staff-feedback' as const,
						selectedStudentId: staffStudentId,
						selectedStudentName: undefined
					}
				: undefined
	};
}
