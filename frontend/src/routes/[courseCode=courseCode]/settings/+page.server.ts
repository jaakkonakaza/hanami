import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
import { loadCourseSettingsPage } from '$lib/course/server/course-settings-page.server';
import { courseSettingsLoadKey } from '$lib/navigation/load-keys';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';
import { requestContextFromEvent } from '$lib/server/backend';
import { idleNavbarSaveControls } from '$lib/navbar/workspace-navbar';

export async function load(event) {
	const { course } = await event.parent();
	if (!course) {
		return {
			course: null,
			settings: null,
			staff: [] as ConfiguredGraderView[],
			draftContext: { tags: [], ltiLoginUrl: null, templateStatus: null },
			highlightLanguageOptions: [],
			workspaceNavbar: undefined
		};
	}
	event.depends(courseSettingsLoadKey(course.id));

	const settingsPage = settleStreamedRegion(
		loadCourseSettingsPage(requestContextFromEvent(event), course),
		{ region: 'course-settings', requestId: event.request.headers.get('x-request-id') }
	);
	const settingsRegion = await prepareStreamedRegion(settingsPage, { kind: 'stream' });
	return {
		course,
		settingsRegion,
		workspaceNavbar: {
			kind: 'course-settings' as const,
			showControls: false,
			codeEditorOpen: false,
			save: idleNavbarSaveControls()
		}
	};
}
