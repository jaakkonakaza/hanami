<script lang="ts">
	import type { LucideProps } from '@lucide/svelte';
	import type { Component } from 'svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import { cn } from '$lib/utils/tailwind';
	import { getToolRailSide } from './tool-rail';

	let {
		icon: Icon,
		label,
		pressed,
		onclick,
		class: className,
		...rest
	}: {
		icon: Component<LucideProps>;
		label: string;
		/** Toggle state; omit for one-shot actions so `aria-pressed` is not rendered. */
		pressed?: boolean;
		onclick?: (event: MouseEvent) => void;
		class?: string;
		[attribute: string]: unknown;
	} = $props();

	const side = getToolRailSide();
</script>

<AppTooltip text={label} placement={side() === 'left' ? 'right' : 'left'}>
	{#snippet trigger(attributes)}
		<button
			{...attributes}
			{...rest}
			type="button"
			{onclick}
			aria-label={label}
			aria-pressed={pressed}
			class={cn(
				'touch-target hover:bg-surface-100-800 inline-flex size-8 items-center justify-center rounded-lg text-surface-700-300 transition-colors hover:text-surface-950-50',
				pressed && 'bg-surface-200-800 text-surface-950-50 shadow-sm',
				className
			)}
		>
			<Icon class="size-4" aria-hidden="true" />
		</button>
	{/snippet}
</AppTooltip>
