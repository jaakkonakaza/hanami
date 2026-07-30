import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { m } from '$lib/paraglide/messages';
import RubricEditorPageTestHarness from './RubricEditorPageTestHarness.svelte';

const exercise = {
	id: 23,
	name: { en: 'Week 1' },
	weekName: { en: 'Python foundations' },
	maxPoints: 50
};

test('waits for a save attempt before showing errors on a new rubric', async () => {
	await page.viewport(1280, 900);
	await render(RubricEditorPageTestHarness, {
		data: {
			course: {
				id: 1,
				slug: 'test-course',
				role: 'TEACHER',
				languages: ['en', 'fi', 'sv']
			},
			exerciseId: exercise.id,
			rubric: null,
			exercise,
			exercises: [{ ...exercise, rubric: null }]
		}
	});

	await page.getByRole('button', { name: /Achievement levels/ }).click();

	await expect.element(page.getByText(m.rubrics_validation_fix_errors())).not.toBeInTheDocument();
	expect(document.querySelectorAll('[aria-invalid="true"]')).toHaveLength(0);

	const save = page.getByRole('button', { name: 'Test save rubric' });
	await expect.element(save).toBeEnabled();
	await save.click();

	await expect.element(page.getByText(m.rubrics_validation_fix_errors())).toBeVisible();
	expect(document.querySelectorAll('[aria-invalid="true"]').length).toBeGreaterThan(0);
	await expect.element(save).toBeDisabled();
});
