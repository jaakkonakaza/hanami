import type { StaffDocumentSummary } from '$lib/documents/document-page';
import type { AssessmentStatus } from '$lib/grading/queueEntry';
import type { ManualSaveStatus } from '$lib/utils/manual-save.svelte';

type NavbarSaveControlsView = {
	status: ManualSaveStatus;
	saving: boolean;
	dirty: boolean;
	formValid: boolean;
	disabled: boolean;
};

export type WorkspaceNavbarViewModel =
	| {
			kind: 'review';
			studentId: string;
			studentName: string | null | undefined;
			feedbacksBase: string;
			documents: StaffDocumentSummary[];
			currentDocument: {
				id: string | null;
				title: string;
				sharedWithStudent: boolean;
				updatedAtMillis: number | null;
			};
			hasMoreDocuments: boolean;
			documentsLoading: boolean;
			documentsLoadError: boolean;
			canUndo: boolean;
			canRedo: boolean;
	  }
	| {
			kind: 'grading-submissions';
			slug: string;
			exerciseId: number | null;
			options: { value: string; label: string }[];
			readyCount: number | null;
			autoAssignDisabled: boolean;
			sendDisabled: boolean;
			sendingAll: boolean;
			readOnly: boolean;
	  }
	| {
			kind: 'rubric-editor';
			slug: string;
			exerciseId: number;
			rubricTitle: string;
			exerciseIndex: number;
			exerciseCount: number;
			missingRubric: boolean;
			isTeacher: boolean;
			isNew: boolean;
			canChangeType: boolean;
			save: NavbarSaveControlsView;
	  }
	| {
			kind: 'grading-workspace';
			studentState: 'pending' | 'empty' | 'ready';
			studentLabel: string;
			groupCount: number;
			assessmentStatus: AssessmentStatus | null;
			switchingStudent: boolean;
			canMovePrevious: boolean;
			canMoveNext: boolean;
			submissionArchiveUrl: string | null;
			submissionAplusUrl: string | null;
			submissionFeedback: string | null;
			toolsPending: boolean;
	  }
	| {
			kind: 'course-settings';
			showControls: boolean;
			codeEditorOpen: boolean;
			save: NavbarSaveControlsView;
	  }
	| {
			kind: 'new-course';
			selected: boolean;
			draftName: string;
			saving: boolean;
			formValid: boolean;
			disabled: boolean;
			codeEditorOpen: boolean;
	  }
	| {
			kind: 'code-question';
	  }
	| {
			kind: 'staff-feedback';
			selectedStudentId: number | null;
			selectedStudentName?: string;
	  };

type NavbarView<K extends WorkspaceNavbarViewModel['kind']> = Extract<
	WorkspaceNavbarViewModel,
	{ kind: K }
>;

export type ReviewNavbarLiveController = Readonly<NavbarView<'review'>> & {
	switchStudent: () => void;
	email: () => void;
	changePublication: (published: boolean) => void;
	undo: () => void;
	redo: () => void;
	loadMoreDocuments: () => void;
};

export type GradingSubmissionsNavbarLiveController = Readonly<NavbarView<'grading-submissions'>> & {
	autoAssign: () => void;
	sendReady: () => void;
};

export type RubricEditorNavbarLiveController = Readonly<NavbarView<'rubric-editor'>> & {
	previousExercise: () => void;
	nextExercise: () => void;
	openExerciseSwitcher: (trigger: HTMLButtonElement) => void;
	saveRubric: () => Promise<boolean>;
	discardRubric: () => void;
	openConfiguration: (trigger: HTMLButtonElement) => void;
	openChangeType: (trigger: HTMLButtonElement) => void;
	openDelete: (trigger: HTMLButtonElement) => void;
};

export type GradingWorkspaceNavbarLiveController = Readonly<NavbarView<'grading-workspace'>> & {
	previousStudent: () => void;
	nextStudent: () => void;
	warmPreviousStudent: () => void;
	warmNextStudent: () => void;
	openStudentSwitcher: () => void;
};

export type CourseSettingsNavbarLiveController = Readonly<NavbarView<'course-settings'>> & {
	saveSettings: () => Promise<boolean>;
	discardSettings: () => void;
	openCodeEditor: (trigger: HTMLButtonElement) => void;
	closeCodeEditor: () => void;
};

export type NewCourseNavbarLiveController = Readonly<NavbarView<'new-course'>> & {
	createCourse: () => Promise<void>;
	openCodeEditor: (trigger: HTMLButtonElement) => void;
	closeCodeEditor: () => void;
};

export type StaffFeedbackNavbarLiveController = Readonly<NavbarView<'staff-feedback'>> & {
	clearStudent: () => void;
};

export type WorkspaceNavbarLiveController =
	| ReviewNavbarLiveController
	| GradingSubmissionsNavbarLiveController
	| RubricEditorNavbarLiveController
	| GradingWorkspaceNavbarLiveController
	| CourseSettingsNavbarLiveController
	| NewCourseNavbarLiveController
	| StaffFeedbackNavbarLiveController;

export function reviewNavbarViewModel(
	input: Omit<NavbarView<'review'>, 'kind'>
): NavbarView<'review'> {
	return {
		kind: 'review',
		...input
	};
}

export function gradingSubmissionsNavbarViewModel(
	input: Omit<NavbarView<'grading-submissions'>, 'kind'>
): NavbarView<'grading-submissions'> {
	return { kind: 'grading-submissions', ...input };
}

export function gradingWorkspaceNavbarViewModel(
	input: Omit<NavbarView<'grading-workspace'>, 'kind'>
): NavbarView<'grading-workspace'> {
	return { kind: 'grading-workspace', ...input };
}

export const idleNavbarSaveControls = (
	overrides: Partial<NavbarSaveControlsView> = {}
): NavbarSaveControlsView => ({
	status: 'idle',
	saving: false,
	dirty: false,
	formValid: true,
	disabled: false,
	...overrides
});
