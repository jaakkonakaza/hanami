import type { WorkspaceNavbarViewModel } from './workspace-navbar';

function unsupportedNavbarKind(kind: never): never {
	throw new Error(`Unsupported workspace navbar kind: ${String(kind)}`);
}

export async function loadWorkspaceNavbarPresenter(kind: WorkspaceNavbarViewModel['kind']) {
	switch (kind) {
		case 'review':
			return {
				kind,
				Component: (await import('$lib/review/ui/ReviewNavbarContent.svelte')).default
			};
		case 'grading-submissions':
			return {
				kind,
				Component: (await import('$lib/grading/submissions/GradingSubmissionsNavbarContent.svelte'))
					.default
			};
		case 'rubric-editor':
			return {
				kind,
				Component: (await import('$lib/grading/rubric-editor/RubricEditorNavbarContent.svelte'))
					.default
			};
		case 'grading-workspace':
			return {
				kind,
				Component: (await import('$lib/grading/workspace-ui/GradingWorkspaceNavbarContent.svelte'))
					.default
			};
		case 'course-settings':
			return {
				kind,
				Component: (await import('$lib/course/CourseSettingsNavbarContent.svelte')).default
			};
		case 'new-course':
			return {
				kind,
				Component: (await import('$lib/course/NewCourseNavbarContent.svelte')).default
			};
		case 'staff-feedback':
			return {
				kind,
				Component: (await import('$lib/feedback/ui/StaffFeedbackNavbarContent.svelte')).default
			};
		case 'code-question':
			return { kind, Component: null };
		default:
			return unsupportedNavbarKind(kind);
	}
}

export type WorkspaceNavbarPresenter = Awaited<ReturnType<typeof loadWorkspaceNavbarPresenter>>;
