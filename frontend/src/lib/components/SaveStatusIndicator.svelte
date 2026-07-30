<script lang="ts">
	import CheckIcon from '@lucide/svelte/icons/check';
	import CircleAlertIcon from '@lucide/svelte/icons/circle-alert';
	import CloudIcon from '@lucide/svelte/icons/cloud';
	import CloudUploadIcon from '@lucide/svelte/icons/cloud-upload';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import { getSaveStatusState } from '$lib/stores/save-status.svelte';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	const saveStatus = getSaveStatusState();

	let lastSavedAt = $state<number | null>(null);
	let tooltipOpenedAt = $state(Date.now());
	let showSavedConfirmation = $state(false);

	function compactElapsedTime(
		timestamp: number,
		now: number
	): { duration: number; unit: 'second' | 'minute' | 'hour' | 'day' } {
		const seconds = Math.max(0, Math.floor((now - timestamp) / 1000));
		if (seconds < 60) return { duration: -seconds, unit: 'second' };
		if (seconds < 3600) return { duration: -Math.floor(seconds / 60), unit: 'minute' };
		if (seconds < 86400) return { duration: -Math.floor(seconds / 3600), unit: 'hour' };
		return { duration: -Math.floor(seconds / 86400), unit: 'day' };
	}

	$effect(() => {
		if (saveStatus.value !== 'saved') return;
		lastSavedAt = Date.now();
		showSavedConfirmation = true;
		const timeout = setTimeout(() => (showSavedConfirmation = false), 3000);
		return () => clearTimeout(timeout);
	});

	const label = $derived.by(() => {
		if (saveStatus.value === 'saving') return m.nav_saving();
		if (saveStatus.value === 'unsaved') return m.nav_unsaved();
		if (saveStatus.value === 'error') return m.nav_save_failed();
		if (saveStatus.value === 'conflict') return m.revision_conflict_title();
		if (lastSavedAt !== null) {
			return m.nav_saved_ago(compactElapsedTime(lastSavedAt, tooltipOpenedAt));
		}
		return m.nav_save_idle();
	});
</script>

<AppTooltip
	text={label}
	placement="bottom"
	onOpenChange={(open) => {
		if (open) tooltipOpenedAt = Date.now();
	}}
>
	{#snippet trigger(attributes)}
		<span
			{...attributes}
			role="status"
			aria-label={label}
			class="flex size-10 shrink-0 items-center justify-center text-surface-950"
		>
			{#if saveStatus.value === 'error' || saveStatus.value === 'conflict'}
				<CircleAlertIcon class="size-4 text-error-800" aria-hidden="true" />
			{:else if saveStatus.value === 'saving' || saveStatus.value === 'unsaved'}
				<CloudUploadIcon
					class={cn('size-4', saveStatus.value === 'saving' && 'animate-pulse')}
					aria-hidden="true"
				/>
			{:else if showSavedConfirmation}
				<span
					class="flex size-5 items-center justify-center rounded-full bg-success-900 text-white"
				>
					<CheckIcon class="size-3.5" aria-hidden="true" />
				</span>
			{:else}
				<CloudIcon class="size-4" aria-hidden="true" />
			{/if}
		</span>
	{/snippet}
</AppTooltip>
