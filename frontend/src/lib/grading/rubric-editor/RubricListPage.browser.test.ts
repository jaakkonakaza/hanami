import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { m } from '$lib/paraglide/messages';
import RubricListPageStoryHarness from './RubricListPageStoryHarness.svelte';

vi.mock(import('$app/navigation'), () => ({
	goto: vi.fn(),
	invalidate: vi.fn()
}));

const course = {
	id: 439,
	slug: 'o1-2025',
	name: 'Ohjelmointi 1',
	role: 'TEACHER' as const
};
const rubrics = [
	{
		exerciseId: 100,
		title: 'Programming style',
		maxTotal: 10,
		revision: 1,
		updatedAtMillis: 1_752_600_000_000,
		type: 'points' as const,
		aggregation: 'sum' as const
	}
];
const exercises = [
	{ id: 100, name: { en: 'Lists' }, weekName: { en: 'Week 1' }, maxPoints: 10 },
	{ id: 102, name: { en: 'Recursion' }, weekName: { en: 'Week 3' }, maxPoints: 20 }
];

test('reconciles the rubric page after an invalidation refreshes route data', async () => {
	const view = await render(RubricListPageStoryHarness, {
		data: { course, rubrics, exercises }
	});

	await expect.element(page.getByText('Programming style', { exact: true })).toBeVisible();
	await expect.element(page.getByText(m.rubrics_type_points(), { exact: true })).toBeVisible();

	await view.rerender({
		data: { course, rubrics: [], exercises }
	});

	await expect
		.element(page.getByText('Programming style', { exact: true }))
		.not.toBeInTheDocument();
	await expect.element(page.getByText(m.rubrics_none(), { exact: true })).toBeVisible();
});

test('omits exercises without a positive maximum from the new-rubric picker', async () => {
	await page.viewport(1024, 900);
	await render(RubricListPageStoryHarness, {
		data: {
			course,
			rubrics,
			exercises: [
				...exercises,
				{ id: 103, name: { en: 'Survey' }, weekName: { en: 'Week 4' }, maxPoints: 0 }
			]
		}
	});

	await page.getByRole('combobox', { name: m.rubrics_new_title() }).click();

	await expect.element(page.getByRole('option', { name: 'Week 3 / Recursion' })).toBeVisible();
	await expect
		.element(page.getByRole('option', { name: 'Week 4 / Survey' }))
		.not.toBeInTheDocument();
});

test('treats a course whose only rubric-less exercises are zero-max as fully covered', async () => {
	await render(RubricListPageStoryHarness, {
		data: {
			course,
			rubrics,
			exercises: [
				exercises[0],
				{ id: 103, name: { en: 'Survey' }, weekName: { en: 'Week 4' }, maxPoints: 0 }
			]
		}
	});

	await expect
		.element(page.getByText(m.rubrics_all_exercises_have_rubrics(), { exact: true }))
		.toBeVisible();
	await expect
		.element(page.getByText(m.rubrics_new_title(), { exact: true }))
		.not.toBeInTheDocument();
});

test('lets an assistant open the read-only rubric view without any editing control', async () => {
	await page.viewport(1024, 900);
	await render(RubricListPageStoryHarness, {
		data: { course: { ...course, role: 'ASSISTANT' as const }, rubrics, exercises }
	});

	await expect.element(page.getByText(m.rubrics_read_only(), { exact: true })).toBeVisible();
	await expect
		.element(page.getByRole('link', { name: m.rubrics_view() }))
		.toHaveAttribute('href', '/o1-2025/grading/rubrics/100');
	await expect.element(page.getByRole('link', { name: m.rubrics_edit() })).not.toBeInTheDocument();
	await expect.element(page.getByTitle(m.pages_more_actions())).not.toBeInTheDocument();
	await expect
		.element(page.getByText(m.rubrics_new_title(), { exact: true }))
		.not.toBeInTheDocument();
});
