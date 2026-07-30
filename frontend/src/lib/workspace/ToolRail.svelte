<script lang="ts">
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';
	import { provideToolRailSide, type ToolRailSide } from './tool-rail';

	let {
		side,
		label,
		from = 'md',
		class: className,
		children,
		...rest
	}: {
		side: ToolRailSide;
		label: string;
		/** Breakpoint the rail appears at; below it the rail is hidden entirely. */
		from?: 'md' | 'lg';
		class?: string;
		children: Snippet;
		[attribute: string]: unknown;
	} = $props();

	provideToolRailSide(() => side);
</script>

<div
	{...rest}
	role="group"
	aria-label={label}
	class={cn(
		'absolute inset-y-0 z-30 hidden w-11 flex-col items-center gap-1 border-surface-200-800 bg-surface-50-950 py-2',
		from === 'md' ? 'md:flex' : 'lg:flex',
		side === 'left' ? 'left-0 border-r' : 'right-0 border-l',
		className
	)}
>
	{@render children()}
</div>
