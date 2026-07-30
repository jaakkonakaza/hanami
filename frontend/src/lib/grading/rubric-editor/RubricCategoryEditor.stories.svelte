<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { Rubric } from '$lib/grading/rubric-model';
	import RubricCategoryEditor from './RubricCategoryEditor.svelte';

	const pointsRubric: Rubric = {
		title: 'Review',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: 'correctness',
				title: { en: 'Correctness', fi: 'Oikeellisuus' },
				maxPoints: 6,
				gradeScale: null,
				phrases: [
					{
						id: 'handles-errors',
						points: 2,
						tone: 'good',
						text: {
							en: 'Handles invalid input without crashing.',
							fi: 'Käsittelee virheellisen syötteen kaatumatta.'
						},
						group: { en: 'Error handling', fi: 'Virheenkäsittely' }
					},
					{
						id: 'edge-case',
						points: -1,
						tone: 'improve',
						text: {
							en: 'The empty graph case still needs attention.',
							fi: 'Tyhjän verkon tapaus vaatii vielä huomiota.'
						}
					}
				]
			}
		]
	};

	const invalidScaleRubric: Rubric = {
		title: 'Review',
		type: 'scale',
		aggregation: 'average',
		outputMaxPoints: 20,
		categories: [
			{
				id: 'timeliness',
				title: { en: 'Timeliness', fi: 'Aikataulu' },
				maxPoints: 0,
				gradeScale: { max: 0, step: 1 },
				phrases: []
			}
		]
	};

	const readOnlyScaleRubric: Rubric = {
		title: 'Review',
		type: 'scale',
		aggregation: 'average',
		outputMaxPoints: 20,
		categories: [
			{
				id: 'style',
				title: { en: 'Code quality', fi: 'Koodin laatu' },
				maxPoints: 0,
				gradeScale: { max: 5, step: 1 },
				phrases: [
					{
						id: 'clear-names',
						points: null,
						tone: 'note',
						text: {
							en: 'Names communicate intent clearly.',
							fi: 'Nimet kuvaavat tarkoitusta selkeästi.'
						}
					}
				]
			}
		]
	};

	const { Story } = defineMeta({
		title: 'Grading/Rubric category editor',
		component: RubricCategoryEditor,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<script lang="ts">
	const pointsRubricState: Rubric = $state(structuredClone(pointsRubric));
	const invalidScaleRubricState: Rubric = $state(structuredClone(invalidScaleRubric));
	const readOnlyScaleRubricState: Rubric = $state(structuredClone(readOnlyScaleRubric));
</script>

<Story name="Teacher editing" asChild>
	<div class="w-[48rem] max-w-[96vw]">
		<RubricCategoryEditor
			rubric={pointsRubricState}
			bind:category={pointsRubricState.categories[0]}
			index={0}
			count={1}
			expanded
			query=""
			language="en"
			isTeacher
			ontoggle={() => undefined}
			onmoveup={() => undefined}
			onmovedown={() => undefined}
			onremove={() => undefined}
			onaddphrase={() => undefined}
			onmovephrase={() => undefined}
			onremovephrase={() => undefined}
		/>
	</div>
</Story>

<Story name="Numeric scale without a maximum" asChild>
	<div class="w-[48rem] max-w-[96vw]">
		<RubricCategoryEditor
			rubric={invalidScaleRubricState}
			bind:category={invalidScaleRubricState.categories[0]}
			index={0}
			count={2}
			expanded
			query=""
			language="fi"
			isTeacher
			ontoggle={() => undefined}
			onmoveup={() => undefined}
			onmovedown={() => undefined}
			onremove={() => undefined}
			onaddphrase={() => undefined}
			onmovephrase={() => undefined}
			onremovephrase={() => undefined}
		/>
	</div>
</Story>

<Story name="Assistant read-only" asChild>
	<div class="w-[40rem] max-w-[94vw]">
		<RubricCategoryEditor
			rubric={readOnlyScaleRubricState}
			bind:category={readOnlyScaleRubricState.categories[0]}
			index={1}
			count={2}
			expanded
			query=""
			language="en"
			isTeacher={false}
			ontoggle={() => undefined}
			onmoveup={() => undefined}
			onmovedown={() => undefined}
			onremove={() => undefined}
			onaddphrase={() => undefined}
			onmovephrase={() => undefined}
			onremovephrase={() => undefined}
		/>
	</div>
</Story>
