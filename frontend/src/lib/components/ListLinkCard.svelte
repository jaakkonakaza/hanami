<script lang="ts">
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import type { LucideProps } from '@lucide/svelte';
	import type { Component } from 'svelte';

	let {
		href,
		icon: Icon,
		title,
		subtitle
	}: {
		href: string;
		icon: Component<LucideProps>;
		title: string;
		subtitle: string;
	} = $props();
</script>

<a
	{href}
	class="flex items-center gap-4 rounded-2xl border border-surface-300-700 p-5 transition-colors hover:bg-surface-100 dark:hover:bg-surface-800"
>
	<span
		class="flex size-11 shrink-0 items-center justify-center rounded-xl bg-primary-100 text-primary-700"
	>
		<Icon class="size-5" />
	</span>
	<span class="min-w-0 flex-1">
		<span class="block truncate font-medium dark:text-surface-100">{title}</span>
		<span class="block text-xs text-surface-600-400">{subtitle}</span>
	</span>
	<ChevronRightIcon class="size-5 shrink-0 text-surface-500" />
</a>
