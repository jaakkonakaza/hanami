import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import RubricRevisionConflict from './RubricRevisionConflict.svelte';
import type { RubricConflict } from './assessment-state.svelte';

const draftOutdated: RubricConflict = {
	kind: 'draft-outdated',
	previousRevision: 3,
	currentRevision: 7,
	removedCategories: [{ en: 'Architecture' }],
	detachedPhraseCount: 2,
	uncategorizedAnnotationCount: 1,
	clearedRatingCount: 1,
	clearedScoreCount: 1
};

test('tells assistants that a teacher must update the draft', async () => {
	await render(RubricRevisionConflict, {
		props: {
			conflict: draftOutdated,
			lang: 'en',
			isTeacher: false,
			onreload: vi.fn(),
			onrebase: vi.fn()
		}
	});

	await expect.element(page.getByRole('alert')).toHaveTextContent('Only a teacher can update it');
	await expect
		.element(page.getByRole('button', { name: 'Review changes' }))
		.not.toBeInTheDocument();
});

test('offers only a reload when the conflict was found at save time, even to a teacher', async () => {
	const onreload = vi.fn();
	await render(RubricRevisionConflict, {
		props: {
			conflict: { kind: 'workspace-outdated' },
			lang: 'en',
			isTeacher: true,
			onreload,
			onrebase: vi.fn()
		}
	});

	await expect
		.element(page.getByRole('alert'))
		.toHaveTextContent('The rubric structure changed while this draft was open');
	await expect
		.element(page.getByRole('button', { name: 'Review changes' }))
		.not.toBeInTheDocument();
	await page.getByRole('button', { name: 'Load latest version' }).click();
	expect(onreload).toHaveBeenCalledOnce();
});
