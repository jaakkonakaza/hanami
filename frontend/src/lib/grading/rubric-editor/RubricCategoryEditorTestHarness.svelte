<script lang="ts">
	import { untrack } from 'svelte';
	import type { Rubric } from '$lib/grading/rubric-model';
	import RubricCategoryEditor from './RubricCategoryEditor.svelte';
	import { editableRubric } from './rubric-editor';
	import { RubricEditorState } from './rubric-editor-state.svelte';

	let {
		rubric,
		language = 'en',
		isTeacher = true
	}: {
		rubric: Rubric;
		language?: string;
		isTeacher?: boolean;
	} = $props();

	const initialLanguage = untrack(() => language);
	const editor = new RubricEditorState(
		editableRubric(
			untrack(() => rubric),
			[initialLanguage]
		),
		[initialLanguage]
	);
</script>

{#if editor.rubric.categories[0]}
	<RubricCategoryEditor
		rubric={editor.rubric}
		bind:category={editor.rubric.categories[0]}
		index={0}
		count={1}
		expanded
		query=""
		{language}
		{isTeacher}
		ontoggle={() => {}}
		onmoveup={() => {}}
		onmovedown={() => {}}
		onremove={() => {}}
		onaddphrase={() => {}}
		onmovephrase={() => {}}
		onremovephrase={() => {}}
	/>
{/if}

<p data-testid="max-points">{editor.rubric.categories[0]?.maxPoints}</p>
