<script lang="ts">
	import CircleAlertIcon from '@lucide/svelte/icons/circle-alert';
	import CircleCheckIcon from '@lucide/svelte/icons/circle-check';
	import InfoIcon from '@lucide/svelte/icons/info';
	import TriangleAlertIcon from '@lucide/svelte/icons/triangle-alert';
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		tone = 'info',
		class: className,
		children
	}: {
		tone?: 'error' | 'warning' | 'info' | 'success';
		class?: string;
		children: Snippet;
	} = $props();

	const toneClass = $derived(
		{
			error: 'preset-tonal-error',
			warning: 'preset-tonal-warning',
			info: 'preset-tonal',
			success: 'preset-tonal-success'
		}[tone]
	);
	const Icon = $derived(
		{
			error: CircleAlertIcon,
			warning: TriangleAlertIcon,
			info: InfoIcon,
			success: CircleCheckIcon
		}[tone]
	);
</script>

<div
	class={cn('flex items-start gap-2 rounded-xl p-3 text-sm', toneClass, className)}
	role={tone === 'error' || tone === 'warning' ? 'alert' : 'status'}
>
	<Icon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
	<div class="min-w-0 flex-1">{@render children()}</div>
</div>
