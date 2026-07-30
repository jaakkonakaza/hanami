<script lang="ts">
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { m } from '$lib/paraglide/messages';
	import { feedbackDisplayDocument, FEEDBACK_FRAME_SANDBOX } from '$lib/aplus/feedback-frame';

	let {
		filename = null,
		feedback,
		href = null,
		onclose
	} = $props<{
		filename?: string | null;
		feedback: string;
		href?: string | null;
		onclose: () => void;
	}>();

	const frameDocument = $derived(feedbackDisplayDocument(feedback));
	const title = $derived(
		filename ? m.file_feedback_title({ filename }) : m.grading_aplus_feedback_title()
	);
	const frameTitle = $derived(
		filename ? m.file_feedback_frame_title({ filename }) : m.grading_aplus_feedback_frame_title()
	);
</script>

<AppDialog
	{title}
	{onclose}
	showClose
	panelClass="max-h-[min(48rem,calc(100dvh-2rem))]"
	bodyClass="flex min-h-0 flex-col gap-3 p-4"
	footerClass="flex flex-wrap justify-end gap-2"
>
	{#if feedback.trim()}
		<iframe
			title={frameTitle}
			sandbox={FEEDBACK_FRAME_SANDBOX}
			referrerpolicy="no-referrer"
			srcdoc={frameDocument}
			class="min-h-80 w-full grow rounded-lg border border-surface-300-700 bg-white"
		></iframe>
	{:else}
		<div
			class="flex min-h-48 items-center justify-center rounded-lg bg-surface-100-900 p-6 text-center text-sm text-surface-700-300"
		>
			{m.file_feedback_empty()}
		</div>
	{/if}
	{#snippet footer()}
		{#if href}
			<a
				{href}
				target="_blank"
				rel="noopener noreferrer"
				class="btn preset-outlined-surface-300-700 btn-sm"
			>
				<ExternalLinkIcon class="size-4" aria-hidden="true" />
				{m.file_open_in_aplus()}
			</a>
		{/if}
	{/snippet}
</AppDialog>
