<script lang="ts">
	import type { Variant } from './pillVariant';

	let {
		languages,
		variant
	}: {
		languages: string[];
		variant: Variant;
	} = $props();

	const compact =
		'rounded-full bg-primary-100 px-1.5 text-[10px] font-medium text-primary-950 dark:bg-primary-950 dark:text-surface-50';

	const chipClass: Record<Variant, string> = {
		queue: compact,
		switcher: compact,
		overview:
			'shrink-0 rounded-full bg-primary-100 px-1.5 py-0.5 text-[10px] font-medium text-primary-950 dark:bg-primary-950 dark:text-surface-50',
		submissions:
			'rounded-full bg-primary-100 px-2 py-0.5 text-xs font-medium text-primary-950 dark:bg-primary-950 dark:text-surface-50'
	};
</script>

{#each languages as lang (lang)}
	<span class={chipClass[variant]}>
		{lang}
	</span>
{/each}
