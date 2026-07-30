<script lang="ts">
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import type { ReviewDocumentSummary } from '$lib/review/review-workspace';
	import type { ReviewNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';

	let {
		review,
		studentName,
		studentId,
		documents,
		feedbacksBase,
		onSwitchStudent,
		onEmail,
		onChangePublication,
		onUndo,
		onRedo,
		hasMoreDocuments = false,
		documentsLoading = false,
		documentsLoadError = false,
		onloadMoreDocuments = () => undefined
	}: {
		review: ReviewState;
		studentName: string | null | undefined;
		studentId: string;
		documents: ReviewDocumentSummary[];
		feedbacksBase: string;
		onSwitchStudent: () => void;
		onEmail: () => void;
		onChangePublication: (published: boolean) => void;
		onUndo: () => void;
		onRedo: () => void;
		hasMoreDocuments?: boolean;
		documentsLoading?: boolean;
		documentsLoadError?: boolean;
		onloadMoreDocuments?: () => void;
	} = $props();

	const navbarController: ReviewNavbarLiveController = {
		kind: 'review',
		get studentId() {
			return studentId;
		},
		get studentName() {
			return studentName;
		},
		get feedbacksBase() {
			return feedbacksBase;
		},
		get documents() {
			return documents;
		},
		get currentDocument() {
			return {
				id: review.documentId,
				title: review.title,
				sharedWithStudent: review.sharedWithStudent,
				updatedAtMillis: review.updatedAtMillis
			};
		},
		get hasMoreDocuments() {
			return hasMoreDocuments;
		},
		get documentsLoading() {
			return documentsLoading;
		},
		get documentsLoadError() {
			return documentsLoadError;
		},
		get canUndo() {
			return review.history.canUndo;
		},
		get canRedo() {
			return review.history.canRedo;
		},
		switchStudent: () => onSwitchStudent(),
		email: () => onEmail(),
		changePublication: (published) => onChangePublication(published),
		undo: () => onUndo(),
		redo: () => onRedo(),
		loadMoreDocuments: () => onloadMoreDocuments()
	};

	useWorkspaceNavbarController(navbarController);
</script>
