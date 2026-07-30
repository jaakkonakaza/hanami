import { expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { m } from '$lib/paraglide/messages';
import { getLocale } from '$lib/paraglide/runtime';
import { languageName } from '$lib/utils/language';
import type { Rubric } from '$lib/grading/rubric-model';
import RubricCategoryListTestHarness from './RubricCategoryListTestHarness.svelte';

const locale = getLocale();

const pointsRubric = (): Rubric => ({
	title: 'Review',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'criterion',
			title: { en: 'Correctness', fi: 'Oikeellisuus' },
			maxPoints: 6,
			gradeScale: null,
			phrases: [
				{
					id: 'phrase',
					points: 2,
					text: { en: 'Handles errors', fi: 'Käsittelee virheet' },
					tone: 'good'
				}
			]
		}
	]
});

/**
 * Renders the real production component tree (RubricCategoryList ->
 * RubricCategoryEditor -> RubricPhraseEditor, the same components and wiring
 * RubricEditorPage.svelte uses) and drives real edits through both hops. A
 * console.warn spy proves the ownership_invalid_mutation warning documented at
 * https://svelte.dev/e/ownership_invalid_mutation does not fire in production,
 * rather than merely asserting the interaction works.
 */
test('edits a category title and a phrase field through the real component tree without an ownership warning', async () => {
	const warnings: unknown[][] = [];
	const consoleWarn = vi.spyOn(console, 'warn').mockImplementation((...args: unknown[]) => {
		warnings.push(args);
	});

	await render(RubricCategoryListTestHarness, { rubric: pointsRubric(), languages: ['en', 'fi'] });

	const titleLabel = m.rubrics_category_title_language({ language: languageName('en', locale) });
	const titleInput = page.getByRole('textbox', { name: titleLabel });
	await expect.element(titleInput).toHaveValue('Correctness');
	await userEvent.fill(titleInput, 'Correctness, revised');
	await expect.element(titleInput).toHaveValue('Correctness, revised');

	const toneSelect = page.getByRole('combobox', { name: m.rubrics_phrase_tone() });
	await toneSelect.selectOptions(m.rubrics_tone_improve());
	await expect.element(toneSelect).toHaveValue('improve');

	const textLabel = m.rubrics_phrase_text_language({ language: languageName('en', locale) });
	const phraseText = page.getByRole('textbox', { name: textLabel });
	await userEvent.fill(phraseText, 'Handles errors gracefully');
	await expect.element(phraseText).toHaveValue('Handles errors gracefully');

	const ownershipWarnings = warnings.filter((args) =>
		args.some((arg) => typeof arg === 'string' && arg.includes('ownership_invalid_mutation'))
	);
	expect(ownershipWarnings).toEqual([]);
	expect(consoleWarn).not.toHaveBeenCalled();

	consoleWarn.mockRestore();
});

test('keeps the only category from being removed and reopening the type chooser', async () => {
	const rubric = pointsRubric();
	await render(RubricCategoryListTestHarness, { rubric, languages: ['en'] });

	await expect
		.element(page.getByRole('button', { name: m.rubrics_remove_category() }))
		.toBeDisabled();

	await page.getByRole('button', { name: m.rubrics_add_category() }).click();

	const removeButtons = page.getByRole('button', { name: m.rubrics_remove_category() });
	await expect.element(removeButtons.nth(0)).toBeEnabled();
	await expect.element(removeButtons.nth(1)).toBeEnabled();
});
