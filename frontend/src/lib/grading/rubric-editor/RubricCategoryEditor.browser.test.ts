import { expect, test } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { m } from '$lib/paraglide/messages';
import { getLocale } from '$lib/paraglide/runtime';
import { languageName } from '$lib/utils/language';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import type { Rubric } from '$lib/grading/rubric-model';
import RubricCategoryEditorTestHarness from './RubricCategoryEditorTestHarness.svelte';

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

const scaleRubric = (): Rubric => ({
	title: 'Review',
	type: 'scale',
	aggregation: 'average',
	outputMaxPoints: 20,
	categories: [
		{
			id: 'criterion',
			title: { en: 'Correctness' },
			maxPoints: 0,
			gradeScale: { max: 0, step: 1 },
			phrases: []
		}
	]
});

const matrixRubric = (): Rubric => ({
	title: 'Review',
	type: 'matrix',
	aggregation: 'sum',
	columns: [{ id: 'meets', title: { en: 'Meets' }, fraction: 100 }],
	categories: [
		{
			id: 'criterion',
			title: { en: 'Correctness' },
			maxPoints: 6,
			gradeScale: null,
			levels: [{ id: 'level-meets', columnId: 'meets', descriptor: { en: 'Fully' } }],
			phrases: [{ id: 'phrase', points: null, text: { en: 'A note' }, tone: 'note' }]
		}
	]
});

test('renders only the active language field and keeps the other language draft on switch', async () => {
	const view = await render(RubricCategoryEditorTestHarness, {
		rubric: pointsRubric(),
		language: 'en'
	});

	const englishLabel = m.rubrics_category_title_language({
		language: languageName('en', locale)
	});
	const finnishLabel = m.rubrics_category_title_language({
		language: languageName('fi', locale)
	});

	const englishTitle = page.getByRole('textbox', { name: englishLabel });
	await expect.element(englishTitle).toHaveValue('Correctness');
	await expect.element(page.getByRole('textbox', { name: finnishLabel })).not.toBeInTheDocument();

	await userEvent.fill(englishTitle, 'Correctness, revised');

	await view.rerender({ language: 'fi' });
	await expect.element(page.getByRole('textbox', { name: englishLabel })).not.toBeInTheDocument();
	await expect
		.element(page.getByRole('textbox', { name: finnishLabel }))
		.toHaveValue('Oikeellisuus');

	await view.rerender({ language: 'en' });
	await expect
		.element(page.getByRole('textbox', { name: englishLabel }))
		.toHaveValue('Correctness, revised');
});

test('shows a max points field for a points rubric and flags an empty value', async () => {
	await render(RubricCategoryEditorTestHarness, { rubric: pointsRubric(), language: 'en' });

	const input = page.getByRole('spinbutton', { name: m.rubrics_max_points() });
	await expect.element(input).toHaveValue(6);

	await userEvent.fill(input, '');
	await expect.element(input).toHaveAttribute('aria-invalid', 'true');
	await expect
		.element(page.getByRole('alert'))
		.toHaveTextContent(m.rubrics_validation_max_points({ max: MAX_GRADING_POINTS }));
});

test('shows the grade scale fields for a scale rubric instead of max points', async () => {
	await render(RubricCategoryEditorTestHarness, { rubric: scaleRubric(), language: 'en' });

	await expect
		.element(page.getByRole('spinbutton', { name: m.rubrics_max_points() }))
		.not.toBeInTheDocument();

	const max = page.getByRole('spinbutton', { name: m.rubrics_grade_scale_max() });
	const step = page.getByRole('spinbutton', { name: m.rubrics_grade_scale_step() });
	await expect.element(max).toHaveAttribute('aria-invalid', 'true');
	await expect.element(step).not.toHaveAttribute('aria-invalid');
	await expect.element(page.getByText(m.rubrics_validation_grade_scale_max())).toBeInTheDocument();

	await userEvent.fill(max, '10');
	await expect.element(max).not.toHaveAttribute('aria-invalid');
});

test('shows a max points field for a matrix rubric, matching points rubrics', async () => {
	await render(RubricCategoryEditorTestHarness, { rubric: matrixRubric(), language: 'en' });

	await expect
		.element(page.getByRole('spinbutton', { name: m.rubrics_max_points() }))
		.toHaveValue(6);
	await expect
		.element(page.getByRole('spinbutton', { name: m.rubrics_grade_scale_max() }))
		.not.toBeInTheDocument();
});

test('shows a phrase points field for a points rubric', async () => {
	await render(RubricCategoryEditorTestHarness, { rubric: pointsRubric(), language: 'en' });
	await expect
		.element(page.getByRole('spinbutton', { name: m.rubrics_points_optional() }))
		.toHaveValue(2);
});

test('hides the phrase points field for a matrix rubric', async () => {
	await render(RubricCategoryEditorTestHarness, { rubric: matrixRubric(), language: 'en' });
	await expect
		.element(page.getByRole('spinbutton', { name: m.rubrics_points_optional() }))
		.not.toBeInTheDocument();
});
