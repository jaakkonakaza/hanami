<script lang="ts">
	import { tick } from 'svelte';
	import type { RubricCategory } from '$lib/grading/rubric-model';
	import { localized } from '$lib/grading/rubric';
	import { m } from '$lib/paraglide/messages';
	import { scrollBehavior } from '$lib/utils/scroll';

	let {
		categories,
		locale,
		activeCategoryId,
		onselect,
		stickyTop = '0px'
	}: {
		categories: RubricCategory[];
		locale: string;
		activeCategoryId: string;
		onselect: (id: string) => void;
		stickyTop?: string;
	} = $props();

	async function selectCategory(id: string) {
		onselect(id);
		await tick();
		const section = document.querySelector<HTMLElement>(`[data-category-id="${CSS.escape(id)}"]`);
		section?.scrollIntoView({ behavior: scrollBehavior(), block: 'start' });
		section
			?.querySelector<HTMLElement>(
				'[data-scope="collapsible"][data-part="trigger"], [data-criterion-title]'
			)
			?.focus({ preventScroll: true });
	}
</script>

<aside class="lg:sticky lg:z-10 lg:self-start" style:top={stickyTop}>
	<label class="block space-y-1 lg:hidden">
		<span class="block text-xs font-medium text-surface-700-300"
			>{m.rubrics_jump_to_category()}</span
		>
		<select
			onchange={(event) => void selectCategory(event.currentTarget.value)}
			class="input bg-surface-50-950 px-3 py-2 text-sm"
		>
			{#each categories as category (category.id)}
				<option value={category.id} selected={category.id === activeCategoryId}
					>{localized(category.title, locale) || m.rubrics_untitled()}</option
				>
			{/each}
		</select>
	</label>
	<nav aria-label={m.rubrics_categories()} class="hidden lg:block">
		<ul class="space-y-1">
			{#each categories as category (category.id)}
				<li>
					<button
						type="button"
						onclick={() => void selectCategory(category.id)}
						class={activeCategoryId === category.id
							? 'w-full truncate rounded-lg bg-primary-100 px-2.5 py-2 text-left text-sm font-medium text-primary-950 dark:bg-primary-950 dark:text-primary-100'
							: 'w-full truncate rounded-lg px-2.5 py-2 text-left text-sm text-surface-700-300 hover:bg-surface-100 hover:text-surface-950-50 dark:hover:bg-surface-800'}
						>{localized(category.title, locale) || m.rubrics_untitled()}</button
					>
				</li>
			{/each}
		</ul>
	</nav>
</aside>
