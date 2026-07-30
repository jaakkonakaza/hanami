import 'vitest/browser';

type WorkspaceNavbarKind =
	| 'review'
	| 'grading-submissions'
	| 'rubric-editor'
	| 'grading-workspace'
	| 'course-settings'
	| 'new-course'
	| 'code-question'
	| 'staff-feedback';

declare module 'vitest/browser' {
	interface BrowserCommands {
		renderNavbarHydrationHarnesses: () => Promise<{
			workspaceNavbars: Record<WorkspaceNavbarKind, string>;
		}>;
	}
}
