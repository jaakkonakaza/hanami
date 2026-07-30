<script lang="ts">
	import { cn, tooltipPill } from '$lib/utils/tailwind';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
	import { formatNumber } from '$lib/utils/number';
	type BadgeColor = 'success' | 'warning' | 'error';

	const {
		points,
		maxPoints,
		loaded = true
	}: { points: number; maxPoints: number; loaded?: boolean } = $props();

	let isLoading = $derived(!loaded);

	const badgeColor: BadgeColor = $derived(
		points === maxPoints ? 'success' : points === 0 ? 'error' : 'warning'
	);

	const color = $derived(
		isLoading
			? 'bg-surface-200-800'
			: {
					'bg-success-400 text-surface-950 dark:bg-success-800 dark:text-surface-50':
						badgeColor === 'success',
					'bg-warning-400 text-surface-950 dark:bg-warning-950 dark:text-surface-50':
						badgeColor === 'warning',
					'bg-error-400 text-surface-950 dark:bg-error-800 dark:text-surface-50':
						badgeColor === 'error'
				}
	);
	const label = $derived(m.point_badge_tooltip({ points, maxPoints }));
	const formattedPoints = $derived(formatNumber(points));
	const formattedMaxPoints = $derived(formatNumber(maxPoints));
	const minWidth = $derived(`${formattedPoints.length + formattedMaxPoints.length + 1}ch`);
	const badgeClass = $derived(
		cn(tooltipPill, 'relative overflow-hidden transition-all duration-300', color)
	);
</script>

{#if isLoading}
	<span
		role="progressbar"
		aria-label={m.point_badge_loading()}
		class={badgeClass}
		style:min-width={minWidth}
	>
		<span class="invisible">{formattedPoints}/{formattedMaxPoints}</span>
		<SkeletonBar as="span" class="absolute inset-0 animate-pulse rounded-full" aria-hidden="true" />
	</span>
{:else}
	<AppTooltip text={label}>
		{#snippet trigger(attributes)}
			<span {...attributes} aria-label={label} class={badgeClass} style:min-width={minWidth}>
				{formattedPoints}/{formattedMaxPoints}
			</span>
		{/snippet}
	</AppTooltip>
{/if}
