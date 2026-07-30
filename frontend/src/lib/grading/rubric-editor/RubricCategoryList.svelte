<script lang="ts">
	import { tick } from 'svelte';
	import type { Rubric, RubricCategory } from '$lib/grading/rubric-model';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import RubricCategoryEditor from './RubricCategoryEditor.svelte';
	import { rubricScrollSpy } from './rubric-scroll-spy';
	import { m } from '$lib/paraglide/messages';
	import { scrollBehavior } from '$lib/utils/scroll';

	let {
		rubric = $bindable(),
		visibleCategories,
		query,
		language,
		isTeacher,
		categoryTitleErrors,
		phraseTextErrors,
		expandedCategories,
		scrollingToCategoryId,
		ontoggle,
		onmove,
		onremove,
		onaddphrase,
		onmovephrase,
		onremovephrase,
		onaddcategory,
		onactive,
		onsettled
	}: {
		rubric: Rubric;
		visibleCategories: RubricCategory[];
		query: string;
		language: string;
		isTeacher: boolean;
		categoryTitleErrors: Set<string>;
		phraseTextErrors: Set<string>;
		expandedCategories: Set<string>;
		scrollingToCategoryId: string | null;
		ontoggle: (categoryId: string, open: boolean) => void;
		onmove: (index: number, offset: -1 | 1) => void;
		onremove: (index: number) => void;
		onaddphrase: (category: RubricCategory) => Promise<string>;
		onmovephrase: (category: RubricCategory, index: number, offset: -1 | 1) => void;
		onremovephrase: (category: RubricCategory, index: number) => void;
		onaddcategory: () => Promise<string>;
		onactive: (id: string) => void;
		onsettled: () => void;
	} = $props();

	async function addCategory() {
		const id = await onaddcategory();
		await tick();
		const section = document.getElementById(`category-${id}`);
		section?.scrollIntoView({ behavior: scrollBehavior(), block: 'start' });
		section?.querySelector<HTMLInputElement>('input[type="text"]')?.focus({ preventScroll: true });
	}

	async function addPhrase(category: RubricCategory) {
		const id = await onaddphrase(category);
		await tick();
		const phrase = document.querySelector<HTMLElement>(`[data-phrase-id="${id}"]`);
		phrase?.scrollIntoView({ behavior: scrollBehavior(), block: 'center' });
		phrase?.querySelector<HTMLTextAreaElement>('textarea')?.focus({ preventScroll: true });
	}
</script>

<div
	class="min-w-0 space-y-4"
	use:rubricScrollSpy={{
		categoryIds: visibleCategories.map((category) => category.id),
		lockedId: scrollingToCategoryId,
		onactive,
		onsettled
	}}
>
	{#if visibleCategories.length === 0}
		<p class="rounded-xl border border-surface-300-700 p-6 text-center text-sm text-surface-600">
			{m.rubrics_no_matching_phrases()}
		</p>
	{/if}
	{#each visibleCategories as category (category.id)}
		{@const categoryIndex = rubric.categories.findIndex(
			(candidate) => candidate.id === category.id
		)}
		<RubricCategoryEditor
			{rubric}
			bind:category={rubric.categories[categoryIndex]}
			index={categoryIndex}
			count={rubric.categories.length}
			expanded={query.trim() !== '' || expandedCategories.has(category.id)}
			{query}
			{language}
			{isTeacher}
			titleError={categoryTitleErrors.has(category.id)}
			{phraseTextErrors}
			ontoggle={(open) => ontoggle(category.id, open)}
			onmoveup={() => onmove(categoryIndex, -1)}
			onmovedown={() => onmove(categoryIndex, 1)}
			onremove={() => onremove(categoryIndex)}
			onaddphrase={() => void addPhrase(category)}
			onmovephrase={(phraseIndex, offset) => onmovephrase(category, phraseIndex, offset)}
			onremovephrase={(phraseIndex) => onremovephrase(category, phraseIndex)}
		/>
	{/each}
	{#if isTeacher}
		<button
			type="button"
			onclick={() => void addCategory()}
			data-rubric-add-category
			class="touch-target btn w-full preset-tonal sm:w-auto"
			><PlusIcon class="size-4" aria-hidden="true" />{m.rubrics_add_category()}</button
		>
	{/if}
</div>
