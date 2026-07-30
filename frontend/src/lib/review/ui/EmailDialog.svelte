<script lang="ts">
	import { untrack } from 'svelte';
	import Loader from '@lucide/svelte/icons/loader';
	import MailIcon from '@lucide/svelte/icons/mail';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import { getThemeState } from '$lib/stores/theme.svelte';
	import RevisionConflictAlert from '$lib/components/RevisionConflictAlert.svelte';
	import type {
		FeedbackEmailDelivery,
		FeedbackEmailInput,
		FeedbackEmailPreview
	} from '$lib/review/feedback-email';

	export type PreviewEmail = (input: FeedbackEmailInput) => Promise<FeedbackEmailPreview>;
	export type SendEmail = (input: FeedbackEmailInput) => Promise<FeedbackEmailDelivery>;

	let {
		review,
		onClose,
		onreload,
		previewEmail,
		sendEmail
	}: {
		review: ReviewState;
		onClose: () => void;
		onreload: () => void;
		previewEmail: PreviewEmail;
		sendEmail: SendEmail;
	} = $props();
	const theme = getThemeState();

	let preparing = $state(true);
	let input = $state<FeedbackEmailInput | null>(null);
	let preview = $state<{ subject: string; html: string } | null>(null);
	let previewError = $state<string | null>(null);
	let sending = $state(false);
	let result = $state<{ sent: boolean; recipients: string[]; error: string | null } | null>(null);
	let failures = $state<{ key: string; reason: string }[] | null>(null);

	/**
	 * The server renders from the saved document, so the editor is flushed before the preview and
	 * the same revision is what the send reuses. The dialog is modal, so nothing can edit in
	 * between.
	 */
	async function savedInput(): Promise<FeedbackEmailInput | null> {
		if (!(await review.save())) {
			previewError = review.conflicted ? m.revision_conflict_body() : m.common_save_failed();
			return null;
		}
		const { documentId, updatedAtMillis } = review;
		if (documentId === null || updatedAtMillis === null) {
			previewError = m.common_save_failed();
			return null;
		}
		return { courseId: review.courseId, documentId, expectedUpdatedAtMillis: updatedAtMillis };
	}

	function applyConflict(): void {
		review.markConflict();
		previewError = m.revision_conflict_body();
	}

	$effect(() => {
		let cancelled = false;
		untrack(() => {
			void (async () => {
				try {
					const saved = await savedInput();
					if (saved === null || cancelled) return;
					input = saved;
					const rendered = await previewEmail(saved);
					if (cancelled) return;
					if (rendered.status === 'ready') preview = rendered;
					else if (rendered.status === 'conflict') applyConflict();
					else failures = rendered.failures;
				} catch (error) {
					if (cancelled) return;
					previewError = error instanceof Error ? error.message : String(error);
				} finally {
					if (!cancelled) preparing = false;
				}
			})();
		});
		return () => {
			cancelled = true;
		};
	});

	async function send() {
		if (!input) return;
		sending = true;
		try {
			const delivery = await sendEmail(input);
			if (delivery.status === 'unavailable') {
				failures = delivery.failures;
				return;
			}
			if (delivery.status === 'conflict') {
				review.markConflict();
				result = { sent: false, recipients: [], error: m.revision_conflict_body() };
				return;
			}
			if (delivery.status === 'failed') {
				result = { sent: false, recipients: [], error: delivery.error };
				return;
			}
			result = { sent: true, recipients: delivery.recipients, error: null };
			review.acceptRevision(delivery.updatedAtMillis);
			review.restoreSharedWithStudent(true);
		} catch (error) {
			result = { sent: false, recipients: [], error: error instanceof Error ? error.message : '' };
		} finally {
			sending = false;
		}
	}
</script>

<AppDialog
	title={m.email_preview_title()}
	size="lg"
	showClose
	onclose={onClose}
	onDefaultAction={send}
	defaultActionDisabled={sending || !preview || failures !== null || result?.sent === true}
	positionerClass="max-md:p-0"
	panelClass="h-[min(85dvh,56rem)] max-md:h-dvh max-md:max-w-none max-md:rounded-none max-md:border-0"
	bodyClass="flex min-h-0 flex-col overflow-hidden p-0"
	footerClass="space-y-2"
>
	<div class="min-h-0 flex-1 overflow-hidden">
		{#if failures}
			<div class="space-y-2 p-4 text-sm text-error-700 dark:text-error-400" role="alert">
				<p>
					{m.email_build_failed({
						files: failures.map((failure) => failure.key).join(', ')
					})}
				</p>
				<ul class="list-disc pl-5 text-xs">
					{#each failures as failure (failure.key)}
						<li>{failure.key}: {failure.reason}</li>
					{/each}
				</ul>
			</div>
		{:else if previewError}
			<div class="p-4 text-sm text-error-700 dark:text-error-400" role="alert">
				{m.email_preview_failed({ error: previewError })}
			</div>
		{:else if preview}
			<iframe
				title={m.email_preview_title()}
				sandbox=""
				srcdoc={preview.html}
				class="block h-full w-full border-0 bg-surface-50-950 outline-none"
				style:color-scheme={theme.effectiveMode}
			></iframe>
		{:else}
			<div class="flex h-full items-center justify-center gap-2 p-4 text-sm text-surface-800-200">
				<Loader class="size-4 animate-spin" aria-hidden="true" />
				{preparing ? m.composer_email_preparing() : m.email_preview_loading()}
			</div>
		{/if}
	</div>
	{#snippet footer()}
		{#if review.conflicted}
			<RevisionConflictAlert {onreload} />
		{/if}
		{#if review.orphanedAnnotationKeys.length > 0}
			<p class="text-xs text-warning-950 dark:text-warning-300">
				{m.email_unemailed_annotations_warning({
					count: review.orphanedAnnotationKeys.length
				})}
			</p>
		{/if}
		<div aria-live="polite">
			{#if result}
				{#if result.sent}
					<p class="text-sm text-success-900 dark:text-success-300">
						{m.email_sent({ recipients: result.recipients.join(', ') })}
					</p>
					{#if result.error}
						<p class="text-sm text-warning-950 dark:text-warning-300" role="alert">
							{result.error}
						</p>
					{/if}
				{:else}
					<p class="text-sm text-error-700 dark:text-error-400" role="alert">
						{m.email_failed({ error: result.error ?? '' })}
					</p>
				{/if}
			{:else}
				<p class="text-xs text-surface-800-200">{m.email_recipients_note()}</p>
			{/if}
		</div>
		<button
			type="button"
			onclick={send}
			disabled={sending || !preview || failures !== null || result?.sent === true}
			class={cn(btnPrimary, 'flex w-full items-center justify-center gap-2 disabled:opacity-50')}
		>
			{#if sending}
				<Loader class="size-4 animate-spin" aria-hidden="true" />
			{:else}
				<MailIcon class="size-4" aria-hidden="true" />
			{/if}
			{sending ? m.email_sending() : m.email_send_button()}
		</button>
	{/snippet}
</AppDialog>
