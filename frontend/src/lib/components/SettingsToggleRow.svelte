<script lang="ts">
	import { Switch } from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		id,
		label,
		hint,
		checked,
		disabled = false,
		icon,
		onCheckedChange,
		class: className
	}: {
		id: string;
		label: string;
		hint?: string;
		checked: boolean;
		disabled?: boolean;
		icon?: Snippet;
		onCheckedChange: (checked: boolean) => void;
		class?: string;
	} = $props();
</script>

<Switch
	{checked}
	{disabled}
	onCheckedChange={(details) => onCheckedChange(details.checked)}
	class={cn(
		'w-full cursor-pointer gap-4 px-4 py-3.5 disabled:cursor-not-allowed disabled:opacity-50',
		className
	)}
>
	<div class="flex min-w-0 flex-1 items-start gap-3">
		{#if icon}
			<span
				class="mt-0.5 flex size-7 shrink-0 items-center justify-center rounded-lg bg-surface-200-800 text-surface-700-300"
			>
				{@render icon()}
			</span>
		{/if}
		<div class="min-w-0">
			<Switch.Label class="text-sm font-medium dark:text-surface-100">{label}</Switch.Label>
			{#if hint}
				<p id={`${id}-hint`} class="mt-0.5 text-xs leading-relaxed text-surface-600-400">
					{hint}
				</p>
			{/if}
		</div>
	</div>
	<Switch.Control
		class="shrink-0 bg-surface-300-700! inset-ring-1 inset-ring-surface-400-600 data-[state=checked]:bg-primary-500! data-[state=checked]:inset-ring-primary-600"
	>
		<Switch.Thumb />
	</Switch.Control>
	<Switch.HiddenInput aria-describedby={hint ? `${id}-hint` : undefined} />
</Switch>
