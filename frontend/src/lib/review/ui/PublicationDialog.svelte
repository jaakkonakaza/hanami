<script lang="ts">
	import EyeIcon from '@lucide/svelte/icons/eye';
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { m } from '$lib/paraglide/messages';
	import { btnPrimary, cn } from '$lib/utils/tailwind';

	let {
		review,
		published,
		onclose
	}: {
		review: ReviewState;
		published: boolean;
		onclose: () => void;
	} = $props();

	let saving = $state(false);
	let failed = $state(false);

	async function confirm() {
		failed = false;
		saving = true;
		const previous = review.sharedWithStudent;
		review.sharedWithStudent = published;
		const success = await review.save();
		saving = false;
		if (!success) {
			review.restoreSharedWithStudent(previous);
			failed = true;
			return;
		}
		onclose();
	}
</script>

<AppDialog
	title={published ? m.document_publish_title() : m.document_unpublish_title()}
	description={published ? m.document_publish_description() : m.document_unpublish_description()}
	{onclose}
	onDefaultAction={confirm}
	defaultActionDisabled={saving}
	bodyClass="space-y-4 p-5"
	footerClass="flex justify-end gap-2"
>
	<div class="flex items-start gap-2.5 rounded-lg preset-tonal p-3 text-sm">
		{#if published}
			<EyeIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
			<p>{m.document_publish_note()}</p>
		{:else}
			<EyeOffIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
			<p>{m.document_unpublish_note()}</p>
		{/if}
	</div>
	{#if failed}
		<p class="text-sm text-error-700 dark:text-error-400">{m.document_publication_failed()}</p>
	{/if}
	{#snippet footer()}
		<button type="button" onclick={onclose} disabled={saving} class="btn preset-tonal btn-sm">
			{m.common_cancel()}
		</button>
		<button type="button" onclick={confirm} disabled={saving} class={cn(btnPrimary, 'btn-sm')}>
			{#if saving}<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />{/if}
			{published ? m.document_publish() : m.document_unpublish()}
		</button>
	{/snippet}
</AppDialog>
