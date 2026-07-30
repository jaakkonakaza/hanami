<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect } from 'storybook/test';
	import type { Rubric } from '$lib/grading/rubric-model';
	import { m } from '$lib/paraglide/messages';
	import RubricMatrixEditorTestHarness, {
		matrixFixture,
		wordyColumns
	} from './RubricMatrixEditorTestHarness.svelte';

	function incompleteRubric(): Rubric {
		const rubric = matrixFixture();
		rubric.columns![0].title = { en: '', fi: '' };
		rubric.categories[1].title = { en: '', fi: '' };
		rubric.categories[1].levels![3].descriptor = { en: '', fi: '' };
		return rubric;
	}

	const { Story } = defineMeta({
		title: 'Grading/Rubric matrix editor',
		component: RubricMatrixEditorTestHarness,
		tags: ['autodocs'],
		parameters: {
			layout: 'padded',
			docs: {
				description: {
					component:
						'Criteria are rows and shared achievement levels are columns, all edited in place. A column header carries the level name and the share of a criterion maximum that level awards; a row header carries the criterion name and its maximum; every cell is a descriptor with its derived points beside it. Below the md breakpoint the table becomes a levels card followed by one card per criterion. The harness owns a RubricEditorState, so each control mutates a real draft.'
				}
			}
		},
		args: { isTeacher: true }
	});
</script>

<Story
	name="Teacher editing"
	args={{ rubric: matrixFixture() }}
	play={async ({ canvas, userEvent }) => {
		const share = canvas.getAllByRole('spinbutton', { name: m.rubrics_matrix_fraction() })[2];
		await userEvent.clear(share);
		await userEvent.type(share, '50');
		await expect(canvas.getByText('10 / 20')).toBeVisible();
	}}
/>

<Story name="Assistant read-only" args={{ rubric: matrixFixture(), isTeacher: false }} />

<Story name="Long level names" args={{ rubric: matrixFixture(wordyColumns()) }} />

<Story name="Missing required text" args={{ rubric: incompleteRubric(), languages: ['en'] }} />

<Story
	name="Phrase drawer open"
	args={{ rubric: matrixFixture() }}
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(
			canvas.getByRole('button', {
				name: m.rubrics_matrix_phrases_toggle({ criterion: 'Correctness' })
			})
		);
		await expect(canvas.getByText(m.rubrics_no_phrases())).toBeVisible();
	}}
/>
