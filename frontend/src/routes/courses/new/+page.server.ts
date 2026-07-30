import { loadCourseCreationCatalog } from '$lib/course/server/course-catalog-page.server';
import { courseCatalogLoadKey } from '$lib/navigation/load-keys';
import { requestContextFromEvent } from '$lib/server/backend';
import { m } from '$lib/paraglide/messages';
import { highlightLanguageOptions } from '$lib/course/server/highlight-language-options.server';

export async function load(event) {
	event.depends(courseCatalogLoadKey);
	const parent = await event.parent();
	return {
		...(await loadCourseCreationCatalog(requestContextFromEvent(event))),
		docsUrl: parent.docsUrl,
		highlightLanguages: highlightLanguageOptions.map((option) => option.value),
		navbarBack: { href: '/courses/new', mobileHref: '/', label: m.settings_new_course_title() },
		workspaceNavbar: {
			kind: 'new-course' as const,
			selected: false,
			draftName: '',
			saving: false,
			formValid: false,
			disabled: true,
			codeEditorOpen: false
		}
	};
}
