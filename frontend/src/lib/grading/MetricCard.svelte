<script lang="ts">
	import { cn } from '$lib/utils/tailwind';
	import { formatNumber } from '$lib/utils/number';

	let {
		label,
		value,
		tone = 'neutral'
	}: {
		label: string;
		value: number;
		tone?: 'neutral' | 'primary' | 'success';
	} = $props();
</script>

<div class="rounded-xl border border-surface-300-700 bg-surface-50-950 px-4 py-3">
	<div
		class={cn(
			'font-display text-2xl font-semibold tabular-nums dark:text-surface-100',
			tone === 'primary' && 'text-primary-800 dark:text-primary-300',
			tone === 'success' && 'text-success-900 dark:text-success-300'
		)}
	>
		{formatNumber(value)}
	</div>
	<div class="mt-0.5 text-xs text-surface-600-400">{label}</div>
</div>
