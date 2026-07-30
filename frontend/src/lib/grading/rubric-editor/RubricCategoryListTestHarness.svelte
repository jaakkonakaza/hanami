<script lang="ts">
	import { untrack } from 'svelte';
	import type { Rubric } from '$lib/grading/rubric-model';
	import RubricCategoryList from './RubricCategoryList.svelte';
	import { editableRubric, rubricEditorValidation } from './rubric-editor';
	import { RubricEditorState } from './rubric-editor-state.svelte';

	let {
		rubric,
		languages = ['en', 'fi'],
		isTeacher = true
	}: {
		rubric: Rubric;
		languages?: string[];
		isTeacher?: boolean;
	} = $props();

	/**
	 * Mirrors RubricEditorPage.svelte's wiring exactly: the same RubricEditorState
	 * construction and the same prop/callback mapping into RubricCategoryList. A
	 * reimplementation here would not exercise the real production ownership chain.
	 */
	const initialLanguages = untrack(() => languages);
	const editor = new RubricEditorState(
		editableRubric(
			untrack(() => rubric),
			initialLanguages,
			false
		),
		initialLanguages
	);
	const validation = $derived(rubricEditorValidation(editor.rubric));
</script>

<RubricCategoryList
	bind:rubric={editor.rubric}
	visibleCategories={editor.visibleCategories}
	query={editor.categoryQuery}
	language={editor.activeLanguage}
	{isTeacher}
	categoryTitleErrors={validation.categoryTitles}
	phraseTextErrors={validation.phraseTexts}
	expandedCategories={editor.expandedCategories}
	scrollingToCategoryId={editor.scrollingToCategoryId}
	ontoggle={(id, open) => editor.toggleCategory(id, open)}
	onmove={(index, offset) => editor.moveCategory(index, offset)}
	onremove={(index) => editor.removeCategory(index)}
	onaddphrase={(category) => editor.addPhrase(category)}
	onmovephrase={(category, index, offset) => editor.movePhrase(category, index, offset)}
	onremovephrase={(category, index) => editor.removePhrase(category, index)}
	onaddcategory={() => editor.addCategory()}
	onactive={(id) => (editor.activeCategoryId = id)}
	onsettled={() => (editor.scrollingToCategoryId = null)}
/>
