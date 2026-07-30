<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, fn, screen } from 'storybook/test';
	import RubricRevisionConflict from './RubricRevisionConflict.svelte';
	import type { RubricConflict } from './assessment-state.svelte';

	const draftOutdated: RubricConflict = {
		kind: 'draft-outdated',
		previousRevision: 3,
		currentRevision: 7,
		removedCategories: [{ en: 'Architecture', fi: 'Arkkitehtuuri' }],
		detachedPhraseCount: 2,
		uncategorizedAnnotationCount: 1,
		clearedRatingCount: 1,
		clearedScoreCount: 1
	};

	const workspaceOutdated: RubricConflict = { kind: 'workspace-outdated' };

	const { Story } = defineMeta({
		title: 'Grading/Rubric revision conflict',
		component: RubricRevisionConflict,
		tags: ['autodocs'],
		parameters: {
			layout: 'padded',
			docs: {
				description: {
					component:
						'Warns a grader that the rubric changed under an open assessment. A draft-outdated conflict carries a summary of the effects, so a teacher can rebase the draft; a workspace-outdated conflict is found when a save is refused and only a reload can resolve it.'
				}
			}
		},
		args: { lang: 'en', onreload: () => undefined, onrebase: () => undefined }
	});
</script>

<Story name="Draft outdated, teacher" args={{ conflict: draftOutdated, isTeacher: true }} />

<Story
	name="Reviewing the changes"
	args={{ conflict: draftOutdated, isTeacher: true, onrebase: fn() }}
	tags={['interactive']}
	play={async ({ args, canvas, userEvent }) => {
		await userEvent.click(canvas.getByRole('button', { name: 'Review changes' }));
		const dialog = screen.getByRole('dialog', { name: 'Update draft to the current rubric?' });
		await expect(dialog).toBeVisible();
		await expect(dialog).toHaveTextContent(
			'These categories and their feedback are removed: Architecture'
		);
		await expect(dialog).toHaveTextContent('Draft rubric revision 3. Current revision 7.');
		await userEvent.click(screen.getByRole('button', { name: 'Update draft' }));
		await expect(args.onrebase).toHaveBeenCalledOnce();
	}}
/>

<Story name="Draft outdated, assistant" args={{ conflict: draftOutdated, isTeacher: false }} />

<Story name="Workspace outdated" args={{ conflict: workspaceOutdated, isTeacher: true }} />
