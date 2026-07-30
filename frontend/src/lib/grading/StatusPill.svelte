<script lang="ts">
	import { cn } from '$lib/utils/tailwind';
	import type { Variant } from './pillVariant';
	import { statusLabel, type AssessmentStatus } from './queueEntry';

	let {
		status,
		variant
	}: {
		status: AssessmentStatus;
		variant: Variant | 'workspace';
	} = $props();

	const label = $derived(statusLabel(status));

	const base: Record<Variant | 'workspace', string> = {
		queue: 'rounded-full px-1.5 py-0.5 text-[10px] font-medium whitespace-nowrap',
		switcher: 'shrink-0 rounded-full px-1.5 py-0.5 text-[10px] font-medium whitespace-nowrap',
		overview: 'shrink-0 rounded-full px-1.5 py-0.5 text-[10px] font-medium whitespace-nowrap',
		submissions: 'rounded-full px-2 py-0.5 text-xs font-medium whitespace-nowrap',
		workspace: 'shrink-0 rounded-full px-1.5 py-0.5 text-[10px] font-medium whitespace-nowrap'
	};

	const compact: Record<'SENT' | 'READY' | 'DRAFT', string> = {
		SENT: 'bg-success-200 text-success-900 dark:bg-success-950 dark:text-success-300',
		READY: 'bg-primary-200 text-primary-950 dark:bg-primary-950 dark:text-surface-50',
		DRAFT: 'bg-surface-300 text-surface-800 dark:bg-surface-800 dark:text-surface-300'
	};

	const colors: Record<Variant | 'workspace', Record<'SENT' | 'READY' | 'DRAFT', string>> = {
		queue: compact,
		switcher: compact,
		overview: {
			SENT: 'bg-success-200 text-success-900 dark:bg-success-950 dark:text-success-300',
			READY: 'bg-primary-100 text-primary-950 dark:bg-primary-950 dark:text-surface-50',
			DRAFT: 'bg-surface-300 text-surface-800 dark:bg-surface-800 dark:text-surface-300'
		},
		submissions: {
			SENT: 'bg-success-200 text-success-900 dark:bg-success-950 dark:text-success-300',
			READY: 'bg-primary-100 text-primary-950 dark:bg-primary-950 dark:text-surface-50',
			DRAFT: 'bg-surface-200-800 text-surface-700-300'
		},
		workspace: {
			SENT: 'bg-success-200 text-success-900 dark:bg-success-800 dark:text-surface-50',
			READY: 'bg-primary-100 text-primary-950 dark:bg-primary-950 dark:text-surface-50',
			DRAFT: 'bg-surface-300-700 text-surface-800-200'
		}
	};
</script>

{#if status && label}
	<span class={cn(base[variant], colors[variant][status])}>
		{label}
	</span>
{/if}
