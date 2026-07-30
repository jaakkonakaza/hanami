import { expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import RubricExerciseSwitcher from './RubricExerciseSwitcher.svelte';

const exercises = [
	{
		id: 18,
		name: { en: 'Resilient data pipeline' },
		weekName: { en: 'Week 2' },
		maxPoints: 100,
		rubric: {
			exerciseId: 18,
			title: 'Pipeline rubric',
			maxTotal: 100,
			revision: 4,
			updatedAtMillis: 1_752_600_000_000,
			type: 'matrix' as const,
			aggregation: 'sum' as const
		}
	},
	{
		id: 19,
		name: { en: 'Quality report' },
		weekName: { en: 'Week 2' },
		maxPoints: 60,
		rubric: {
			exerciseId: 19,
			title: 'Analytic quality',
			maxTotal: 60,
			revision: 2,
			updatedAtMillis: 1_752_600_000_000,
			type: 'scale' as const,
			aggregation: 'average' as const
		}
	},
	{
		id: 20,
		name: { en: 'Capstone' },
		weekName: { en: 'Week 3' },
		maxPoints: 200,
		rubric: null
	}
];

test('searches rubric titles and exposes grading mode, status, and missing rubrics', async () => {
	const onselect = vi.fn();
	const onclose = vi.fn();
	await render(RubricExerciseSwitcher, {
		exercises,
		currentExerciseId: 18,
		currentDirty: true,
		onselect,
		onclose
	});

	const search = page.getByRole('combobox', {
		name: 'Search assignments and rubrics'
	});
	const listbox = page.getByRole('listbox');
	await expect.element(search).toHaveAttribute('aria-controls', 'rubric-exercise-option-listbox');
	await expect.element(search).toHaveAttribute('aria-expanded', 'true');
	await expect.element(listbox).toHaveAttribute('id', 'rubric-exercise-option-listbox');
	const options = await page.getByRole('option').all();
	expect(options).toHaveLength(3);
	await expect.element(options[0]).toHaveAttribute('aria-selected', 'true');
	await search.click();
	await expect.element(search).toHaveFocus();
	await userEvent.keyboard('{ArrowDown}');
	await expect.element(options[1]).toHaveAttribute('aria-selected', 'true');

	await expect.element(page.getByText('Week 2', { exact: true })).toBeVisible();
	await expect.element(page.getByText('Week 3', { exact: true })).toBeVisible();
	await expect.element(page.getByText('Unsaved changes', { exact: true })).toBeVisible();
	const capstone = page.getByText('Capstone', { exact: true });
	await expect.element(capstone).toBeVisible();
	const capstoneText = (await capstone.element()).closest('button')?.textContent ?? '';
	expect(capstoneText.match(/No rubric/g)).toHaveLength(1);
	expect(capstoneText).toContain('Max points: 200');

	await search.fill('Analytic quality');
	await expect.element(page.getByText('Quality report', { exact: true })).toBeVisible();
	await expect
		.element(page.getByText('Resilient data pipeline', { exact: true }))
		.not.toBeInTheDocument();

	await page.getByText('Quality report', { exact: true }).click();
	expect(onselect).toHaveBeenCalledWith(19);
	expect(onclose).toHaveBeenCalledOnce();
});

test('resets keyboard selection when filtering changes the result set', async () => {
	const onselect = vi.fn();
	await render(RubricExerciseSwitcher, {
		exercises,
		currentExerciseId: 18,
		currentDirty: false,
		onselect,
		onclose: vi.fn()
	});

	const search = page.getByRole('combobox', {
		name: 'Search assignments and rubrics'
	});
	await search.click();
	await expect.element(search).toHaveFocus();
	await userEvent.keyboard('{ArrowDown}');
	await expect
		.element((await page.getByRole('option').all())[1])
		.toHaveAttribute('aria-selected', 'true');

	await search.fill('Week 2');
	const filteredOptions = await page.getByRole('option').all();
	expect(filteredOptions).toHaveLength(2);
	await expect.element(filteredOptions[0]).toHaveAttribute('aria-selected', 'true');

	await userEvent.keyboard('{Enter}');
	expect(onselect).toHaveBeenCalledWith(18);
});
