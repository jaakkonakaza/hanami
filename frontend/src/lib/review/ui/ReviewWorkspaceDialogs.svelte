<script lang="ts">
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { previewFeedbackEmail, sendFeedbackEmail } from '$lib/review/email.remote';
	import { m } from '$lib/paraglide/messages';
	import type { FileLocator } from '$lib/submissions/model/file-ref';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import type {
		ReviewDocumentSummary,
		ReviewRemovalPrompt,
		ReviewStudentList
	} from '$lib/review/review-workspace';
	import { btnPrimary } from '$lib/utils/tailwind';
	import FileQuickOpen from './FileQuickOpen.svelte';
	import KeyboardHelp from './KeyboardHelp.svelte';
	import PublicationDialog from './PublicationDialog.svelte';
	import RemoveBlockConfirm from './RemoveBlockConfirm.svelte';
	import StudentSwitcher from './StudentSwitcher.svelte';
	import StudentSwitcherSkeleton from './StudentSwitcherSkeleton.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { reviewWorkspaceLoadKey } from '$lib/navigation/load-keys';
	import type { StreamedRegion } from '$lib/navigation/streamed-region';

	let {
		review,
		courseId,
		courseSlug,
		studentId,
		studentSwitcher,
		documents,
		hasMoreDocuments = false,
		documentsLoading = false,
		documentsLoadError = false,
		onloadMoreDocuments = () => undefined,
		switcherOpen = $bindable(),
		quickOpenOpen = $bindable(),
		removal = $bindable(),
		emailOpen = $bindable(),
		publicationTarget = $bindable(),
		helpOpen = $bindable(),
		onActivateFile,
		onReloadConflict
	}: {
		review: ReviewState;
		courseId: number;
		courseSlug: string;
		studentId: string;
		studentSwitcher: Promise<StreamedRegion<ReviewStudentList>>;
		documents: ReviewDocumentSummary[];
		hasMoreDocuments?: boolean;
		documentsLoading?: boolean;
		documentsLoadError?: boolean;
		onloadMoreDocuments?: () => void;
		switcherOpen: boolean;
		quickOpenOpen: boolean;
		removal: ReviewRemovalPrompt | null;
		emailOpen: boolean;
		publicationTarget: boolean | null;
		helpOpen: boolean;
		onActivateFile: (target: string | FileLocator) => void;
		onReloadConflict: () => void;
	} = $props();

	let switcherReturnFocus = $state<HTMLElement | null>(null);
	let switcherWasOpen = false;
	$effect(() => {
		if (switcherOpen && !switcherWasOpen) {
			switcherReturnFocus =
				document.activeElement instanceof HTMLElement ? document.activeElement : null;
		}
		switcherWasOpen = switcherOpen;
	});
</script>

{#if switcherOpen}
	{#await studentSwitcher}
		<StudentSwitcherSkeleton
			onclose={() => (switcherOpen = false)}
			returnFocus={switcherReturnFocus}
		/>
	{:then result}
		{#if result.ok}
			<StudentSwitcher
				data={result.value}
				{courseId}
				slug={courseSlug}
				currentStudentId={studentId}
				{documents}
				currentDocumentId={review.documentId}
				{hasMoreDocuments}
				{documentsLoading}
				{documentsLoadError}
				{onloadMoreDocuments}
				onclose={() => (switcherOpen = false)}
				returnFocus={switcherReturnFocus}
			/>
		{:else}
			<AppDialog
				title={m.students_switch()}
				titleHidden
				align="top"
				onclose={() => (switcherOpen = false)}
				returnFocus={switcherReturnFocus}
			>
				<RegionLoadError
					dependency={reviewWorkspaceLoadKey(courseId, studentId)}
					requestId={result.requestId}
				/>
			</AppDialog>
		{/if}
	{/await}
{/if}

{#if quickOpenOpen}
	<FileQuickOpen {review} onActivate={onActivateFile} onclose={() => (quickOpenOpen = false)} />
{/if}

{#if removal}
	<RemoveBlockConfirm
		title={removal.title}
		body={removal.body}
		onKeepComments={removal.keep}
		onDeleteComments={removal.remove}
		onCancel={() => (removal = null)}
	/>
{/if}

{#if emailOpen}
	<svelte:boundary>
		{#snippet pending()}
			<AppDialog
				title={m.email_preview_loading()}
				showClose
				onclose={() => (emailOpen = false)}
				bodyClass="p-5"
			>
				<LoaderIcon class="size-5 animate-spin" />
			</AppDialog>
		{/snippet}

		{#snippet failed(_error, reset)}
			<AppDialog
				title={m.email_preview_failed({ error: '' })}
				showClose
				onclose={() => (emailOpen = false)}
				footerClass="flex justify-end gap-2"
			>
				{#snippet footer()}
					<button type="button" class="btn preset-tonal" onclick={() => (emailOpen = false)}>
						{m.common_cancel()}
					</button>
					<button type="button" class={btnPrimary} onclick={reset}>{m.common_retry()}</button>
				{/snippet}
			</AppDialog>
		{/snippet}

		{#await import('./EmailDialog.svelte') then { default: EmailDialog }}
			<EmailDialog
				{review}
				previewEmail={previewFeedbackEmail}
				sendEmail={sendFeedbackEmail}
				onClose={() => (emailOpen = false)}
				onreload={onReloadConflict}
			/>
		{/await}
	</svelte:boundary>
{/if}

{#if publicationTarget !== null}
	<PublicationDialog
		{review}
		published={publicationTarget}
		onclose={() => (publicationTarget = null)}
	/>
{/if}

{#if helpOpen}
	<KeyboardHelp onclose={() => (helpOpen = false)} />
{/if}
