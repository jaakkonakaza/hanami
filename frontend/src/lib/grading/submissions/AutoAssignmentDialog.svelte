<script lang="ts">
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import WandSparklesIcon from '@lucide/svelte/icons/wand-sparkles';
	import { Switch } from '@skeletonlabs/skeleton-svelte';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { m } from '$lib/paraglide/messages';
	import { btnPrimary } from '$lib/utils/tailwind';

	let {
		running,
		replaceExisting,
		total,
		unassigned,
		onReplaceExistingChange,
		onCancel,
		onConfirm
	}: {
		running: boolean;
		replaceExisting: boolean;
		total: number;
		unassigned: number;
		onReplaceExistingChange: (value: boolean) => void;
		onCancel: () => void;
		onConfirm: () => void;
	} = $props();
</script>

<AppDialog
	title={m.assignments_auto_confirm_title()}
	description={replaceExisting
		? m.assignments_auto_confirm_replace({ count: total })
		: m.assignments_auto_confirm_unassigned({ count: unassigned })}
	onclose={onCancel}
	onDefaultAction={onConfirm}
	defaultActionDisabled={running}
	bodyClass="space-y-4 p-5"
	footerClass="flex justify-end gap-2"
>
	<Switch
		checked={replaceExisting}
		onCheckedChange={(details) => onReplaceExistingChange(details.checked)}
		class="w-full cursor-pointer rounded-lg bg-surface-100-900 p-3 text-sm"
	>
		<span class="min-w-0 flex-1">
			<Switch.Label class="block font-medium dark:text-surface-100"
				>{m.assignments_replace_existing()}</Switch.Label
			>
			<span class="text-surface-600-400">{m.assignments_replace_existing_hint()}</span>
		</span>
		<Switch.Control class="shrink-0"><Switch.Thumb /></Switch.Control>
		<Switch.HiddenInput />
	</Switch>
	{#snippet footer()}
		<button type="button" onclick={onCancel} class="btn preset-tonal">{m.common_cancel()}</button>
		<button type="button" onclick={onConfirm} disabled={running} class={btnPrimary}>
			{#if running}<LoaderIcon
					class="size-4 animate-spin"
					aria-hidden="true"
				/>{:else}<WandSparklesIcon class="size-4" aria-hidden="true" />{/if}
			{m.assignments_auto_confirm()}
		</button>
	{/snippet}
</AppDialog>
