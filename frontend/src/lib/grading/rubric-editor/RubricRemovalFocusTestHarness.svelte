<script lang="ts">
	import type { Rubric, RubricCategory } from '$lib/grading/rubric-model';
	import RubricCategoryEditor from './RubricCategoryEditor.svelte';

	const rubric = $state<Rubric>({
		title: 'Removal focus',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: 'first-category',
				title: { en: 'First category' },
				maxPoints: 5,
				gradeScale: null,
				phrases: [
					{
						id: 'first-phrase',
						text: { en: 'First phrase' },
						points: 0,
						tone: 'note',
						group: null
					},
					{
						id: 'second-phrase',
						text: { en: 'Second phrase' },
						points: 0,
						tone: 'note',
						group: null
					}
				]
			},
			{
				id: 'second-category',
				title: { en: 'Second category' },
				maxPoints: 5,
				gradeScale: null,
				phrases: []
			}
		]
	});

	function removeCategory(index: number) {
		rubric.categories.splice(index, 1);
	}

	function removePhrase(category: RubricCategory, index: number) {
		category.phrases.splice(index, 1);
	}
</script>

{#each rubric.categories as category, index (category.id)}
	<RubricCategoryEditor
		{rubric}
		bind:category={rubric.categories[index]}
		{index}
		count={rubric.categories.length}
		expanded
		query=""
		language="en"
		isTeacher
		ontoggle={() => {}}
		onmoveup={() => {}}
		onmovedown={() => {}}
		onremove={() => removeCategory(index)}
		onaddphrase={() => {}}
		onmovephrase={() => {}}
		onremovephrase={(phraseIndex) => removePhrase(category, phraseIndex)}
	/>
{/each}

<button type="button" data-rubric-add-category>Add category</button>
