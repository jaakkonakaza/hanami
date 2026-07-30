<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, fn } from 'storybook/test';
	import type { Rubric } from '$lib/grading/rubric-model';
	import RubricSummaryBar from './RubricSummaryBar.svelte';

	const onmatchmaximum = fn();
	const onaggregationchange = fn();

	const pointsRubric: Rubric = {
		title: 'Code review',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{ id: 'correctness', title: { en: 'Correctness' }, maxPoints: 6, phrases: [] },
			{ id: 'style', title: { en: 'Style' }, maxPoints: 4, phrases: [] }
		]
	};

	const scaleRubric: Rubric = {
		title: 'Essay',
		type: 'scale',
		aggregation: 'average',
		outputMaxPoints: 20,
		categories: [
			{
				id: 'holistic',
				title: { en: 'Holistic impression' },
				maxPoints: 0,
				gradeScale: { max: 100, step: 5 },
				phrases: []
			}
		]
	};

	const matrixRubric: Rubric = {
		title: 'Project',
		type: 'matrix',
		aggregation: 'sum',
		columns: [
			{ id: 'developing', title: { en: 'Developing' }, fraction: 50 },
			{ id: 'meets', title: { en: 'Meets' }, fraction: 80 }
		],
		categories: [
			{
				id: 'criterion',
				title: { en: 'Criterion' },
				maxPoints: 4,
				levels: [
					{ id: 'level-a', columnId: 'developing', descriptor: { en: 'Partly there' } },
					{ id: 'level-b', columnId: 'meets', descriptor: { en: 'Fully there' } }
				],
				phrases: []
			}
		]
	};

	const { Story } = defineMeta({
		title: 'Grading/Rubric summary bar',
		component: RubricSummaryBar,
		tags: ['autodocs'],
		parameters: {
			layout: 'padded',
			docs: {
				description: {
					component:
						'Lets teachers choose whether criterion scores are summed or averaged, and reports whether the resulting rubric maximum matches the assignment.'
				}
			}
		},
		args: {
			isTeacher: true,
			onmatchmaximum,
			onaggregationchange
		}
	});
</script>

<Story
	name="Matching total"
	args={{ rubric: pointsRubric, exerciseMaxPoints: 10 }}
	play={async ({ canvas }) => {
		await expect(canvas.getByText('10 of 10 points')).toBeVisible();
		await expect(canvas.getByText('Sum')).toBeVisible();
		await expect(
			canvas.queryByRole('button', { name: /Distribute evenly/ })
		).not.toBeInTheDocument();
	}}
/>

<Story
	name="Mismatched total"
	args={{ rubric: pointsRubric, exerciseMaxPoints: 15 }}
	play={async ({ canvas, userEvent }) => {
		await expect(canvas.getByText('10 of 15 points')).toBeVisible();
		const distribute = canvas.getByRole('button', { name: /Distribute evenly/ });
		await expect(distribute).toBeVisible();
		await userEvent.click(distribute);
		await expect(onmatchmaximum).toHaveBeenCalled();
	}}
/>

<Story
	name="Scale rubric"
	args={{ rubric: scaleRubric, exerciseMaxPoints: 20 }}
	play={async ({ canvas }) => {
		await expect(canvas.getByText('Averages criterion percentages into 20 points')).toBeVisible();
		await expect(
			canvas.queryByRole('button', { name: /Use the assignment maximum/ })
		).not.toBeInTheDocument();
	}}
/>

<Story
	name="Scale total mismatch"
	args={{ rubric: scaleRubric, exerciseMaxPoints: 30 }}
	play={async ({ canvas, userEvent }) => {
		await expect(canvas.getByText('20 of 30 points')).toBeVisible();
		const match = canvas.getByRole('button', { name: /Use the assignment maximum/ });
		await expect(match).toBeVisible();
		await userEvent.click(match);
		await expect(onmatchmaximum).toHaveBeenCalled();
	}}
/>

<Story
	name="Assignment maximum unknown"
	args={{ rubric: pointsRubric, exerciseMaxPoints: null }}
	play={async ({ canvas }) => {
		await expect(canvas.getByText('Total max points: 10')).toBeVisible();
		await expect(canvas.queryByRole('button')).not.toBeInTheDocument();
	}}
/>

<Story
	name="Scale without an assignment maximum"
	args={{ rubric: scaleRubric, exerciseMaxPoints: null }}
	play={async ({ canvas }) => {
		await expect(canvas.getByText('Averages criterion percentages into 20 points')).toBeVisible();
		await expect(
			canvas.queryByRole('button', { name: /Use the assignment maximum/ })
		).not.toBeInTheDocument();
	}}
/>

<Story
	name="Change aggregation"
	args={{ rubric: pointsRubric, exerciseMaxPoints: 10 }}
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(canvas.getByText('Average'));
		await expect(onaggregationchange).toHaveBeenCalledWith('average');
	}}
/>

<Story
	name="Matrix with unreachable full marks"
	args={{ rubric: matrixRubric, exerciseMaxPoints: 6 }}
	play={async ({ canvas }) => {
		await expect(canvas.getByText('4 of 6 points')).toBeVisible();
		await expect(canvas.getByRole('button', { name: /Distribute evenly/ })).toBeVisible();
		await expect(
			canvas.getByText(/Full points are unreachable because no column awards/)
		).toBeVisible();
	}}
/>

<Story
	name="Distribute hidden when it cannot succeed"
	args={{
		rubric: {
			...pointsRubric,
			categories: [
				...pointsRubric.categories,
				{ id: 'extra', title: { en: 'Extra' }, maxPoints: 1, phrases: [] }
			]
		},
		exerciseMaxPoints: 2
	}}
	play={async ({ canvas }) => {
		await expect(canvas.getByText('11 of 2 points')).toBeVisible();
		await expect(
			canvas.queryByRole('button', { name: /Distribute evenly/ })
		).not.toBeInTheDocument();
	}}
/>

<Story name="Read-only" args={{ rubric: pointsRubric, exerciseMaxPoints: 15, isTeacher: false }} />
