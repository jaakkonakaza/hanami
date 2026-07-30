<script lang="ts">
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import ToneDot from '$lib/annotations/ToneDot.svelte';
	import type { AnnotationTone } from '$lib/annotations/models';
	import { RUBRIC_TONES } from '$lib/annotations/tone';
	import { m } from '$lib/paraglide/messages';

	let {
		value,
		choices = RUBRIC_TONES,
		meaning = 'grading',
		disabled = false,
		open = $bindable(false),
		onchange,
		class: className
	}: {
		value: AnnotationTone;
		choices?: readonly AnnotationTone[];
		meaning?: 'grading' | 'decorative';
		disabled?: boolean;
		open?: boolean;
		onchange: (tone: AnnotationTone) => void;
		class?: string;
	} = $props();

	const gradingLabel = (tone: AnnotationTone) =>
		tone === 'good'
			? m.grading_tone_positive()
			: tone === 'info'
				? m.annotation_tone_information()
				: tone === 'improve'
					? m.grading_tone_negative()
					: m.grading_tone_neutral();

	const decorativeLabel = (tone: AnnotationTone) =>
		tone === 'good'
			? m.annotation_color_green()
			: tone === 'info'
				? m.annotation_color_blue()
				: tone === 'improve'
					? m.annotation_color_red()
					: m.annotation_color_yellow();

	const label = (tone: AnnotationTone) =>
		meaning === 'decorative' ? decorativeLabel(tone) : gradingLabel(tone);
	const pickerLabel = $derived(
		meaning === 'decorative' ? m.annotation_color_change() : m.grading_tone_change()
	);
</script>

<AppMenu
	bind:open
	triggerDisabled={disabled}
	triggerTitle={pickerLabel}
	triggerClass={className}
	positioning={{ placement: 'bottom-start' }}
	contentClass={meaning === 'decorative' ? 'min-w-0 p-1' : 'min-w-36'}
>
	{#snippet trigger()}
		<ToneDot tone={value} symbol={meaning !== 'decorative'} />
		<span class="sr-only">{pickerLabel}</span>
	{/snippet}
	{#if meaning === 'decorative'}
		<div class="flex items-center gap-1 px-1">
			{#each choices as tone (tone)}
				<button
					type="button"
					role="menuitem"
					aria-label={label(tone)}
					title={label(tone)}
					onclick={() => onchange(tone)}
					class="rounded-full p-1 outline-none hover:bg-surface-100 focus-visible:ring-2 focus-visible:ring-focus-ring dark:hover:bg-surface-800"
				>
					<ToneDot {tone} symbol={false} class="size-4" />
				</button>
			{/each}
		</div>
	{:else}
		{#each choices as tone (tone)}
			<AppMenuItem onclick={() => onchange(tone)} class="flex items-center gap-2">
				<ToneDot {tone} />
				{label(tone)}
			</AppMenuItem>
		{/each}
	{/if}
</AppMenu>
