<script lang="ts">
	import PointBadge from '$lib/aplus/PointBadge.svelte';
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';

	let {
		href,
		name,
		points,
		maxPoints,
		showPoints = true
	}: {
		href: string;
		name: string;
		points: number;
		maxPoints: number;
		showPoints?: boolean;
	} = $props();
</script>

<a
	{href}
	target="_blank"
	rel="noopener noreferrer"
	class="flex max-w-full min-w-0 shrink items-center gap-1.5 text-xs text-surface-800-200 hover:underline"
>
	<span class="truncate">{name}</span>
	<ExternalLinkIcon class="size-3 shrink-0" aria-hidden="true" />
	{#if showPoints}<PointBadge {points} {maxPoints} />{/if}
</a>
