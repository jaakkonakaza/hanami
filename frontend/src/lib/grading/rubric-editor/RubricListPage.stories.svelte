<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import RubricListPageStoryHarness from './RubricListPageStoryHarness.svelte';

	const data = {
		course: { id: 439, slug: 'o1-2025', name: 'Ohjelmointi 1', role: 'TEACHER' as const },
		rubrics: [
			{
				exerciseId: 100,
				title: 'Programming style',
				maxTotal: 10,
				revision: 1,
				updatedAtMillis: 1_752_600_000_000,
				type: 'points' as const,
				aggregation: 'sum' as const
			},
			{
				exerciseId: 101,
				title: 'Correctness',
				maxTotal: 20,
				revision: 1,
				updatedAtMillis: 1_752_600_000_000,
				type: 'matrix' as const,
				aggregation: 'sum' as const
			}
		],
		exercises: [
			{ id: 100, name: { en: 'Lists' }, weekName: { en: 'Week 1' }, maxPoints: 10 },
			{ id: 101, name: { en: 'Classes' }, weekName: { en: 'Week 2' }, maxPoints: 20 },
			{ id: 102, name: { en: 'Recursion' }, weekName: { en: 'Week 3' }, maxPoints: 30 }
		]
	};

	const { Story } = defineMeta({
		title: 'Grading/Rubric list',
		component: RubricListPageStoryHarness,
		tags: ['autodocs'],
		args: { data }
	});
</script>

<Story name="Default" />

<Story
	name="Assistant read-only"
	args={{ data: { ...data, course: { ...data.course, role: 'ASSISTANT' as const } } }}
/>
