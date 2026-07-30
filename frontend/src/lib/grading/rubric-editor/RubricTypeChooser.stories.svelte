<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, fn } from 'storybook/test';
	import RubricTypeChooser from './RubricTypeChooser.svelte';

	const onchoose = fn();

	const { Story } = defineMeta({
		title: 'Grading/Rubric type chooser',
		component: RubricTypeChooser,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'The three scoring-type cards for a brand-new rubric, in plain teacher language, reporting the choice back through onchoose. Presentational only: it renders no heading, so the empty-state page and the "change type" AppDialog each supply their own heading context around it.'
				}
			}
		},
		args: {
			onchoose
		}
	});
</script>

<Story name="Default" />

<Story name="Dark theme" globals={{ theme: 'dark' }} />

<Story
	name="Choice interaction"
	tags={['interactive']}
	play={async ({ canvas, userEvent }) => {
		const matrix = canvas.getByRole('button', { name: /Achievement levels/ });
		const points = canvas.getByRole('button', { name: /Point deductions/ });
		const scale = canvas.getByRole('button', { name: /Numeric scale/ });
		await expect(matrix).toBeVisible();
		await expect(points).toBeVisible();
		await expect(scale).toBeVisible();

		await userEvent.click(points);
		await expect(onchoose).toHaveBeenCalledWith('points');
	}}
/>
