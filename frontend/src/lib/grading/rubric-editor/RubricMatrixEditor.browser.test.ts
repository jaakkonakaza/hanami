import { expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { m } from '$lib/paraglide/messages';
import RubricMatrixEditorTestHarness, {
	matrixFixture
} from './RubricMatrixEditorTestHarness.svelte';

const DESKTOP: [number, number] = [1280, 900];
const MOBILE: [number, number] = [414, 900];

function criterionRows(): HTMLTableRowElement[] {
	return [...document.querySelectorAll<HTMLTableRowElement>('tr[data-criterion-row]')];
}

/** Cell zero of a criterion row is its row header, so a column index is offset by one. */
function badgeText(row: HTMLTableRowElement, columnIndex: number): string {
	return row.cells[columnIndex + 1].querySelector('span.font-display')!.textContent!.trim();
}

test('recomputes a whole column of point badges when its share changes', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	expect(criterionRows().map((row) => badgeText(row, 2))).toEqual(['16 / 20', '8 / 10', '8 / 10']);

	await page.getByRole('spinbutton', { name: m.rubrics_matrix_fraction() }).nth(2).fill('50');

	await vi.waitFor(() => {
		expect(criterionRows().map((row) => badgeText(row, 2))).toEqual([
			'10 / 20',
			'5 / 10',
			'5 / 10'
		]);
	});
	expect(criterionRows().map((row) => badgeText(row, 3))).toEqual([
		'20 / 20',
		'10 / 10',
		'10 / 10'
	]);
});

test('balances every level percentage when a level is added', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	await page.getByRole('button', { name: m.rubrics_matrix_add_column() }).click();

	const shares = await page.getByRole('spinbutton', { name: m.rubrics_matrix_fraction() }).all();
	const inputs = await Promise.all(shares.map((share) => share.element()));
	expect(inputs.map((input) => (input as HTMLInputElement).value)).toEqual([
		'0',
		'25',
		'50',
		'75',
		'100'
	]);
});

test('echoes a share the model refused back into its own field', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	const shares = page.getByRole('spinbutton', { name: m.rubrics_matrix_fraction() });

	// The column already sits at the clamp, so the model never changes and only the echo can correct it.
	await shares.nth(3).fill('150');
	await expect.element(shares.nth(3)).toHaveValue(100);
	expect(criterionRows().map((row) => badgeText(row, 3))).toEqual([
		'20 / 20',
		'10 / 10',
		'10 / 10'
	]);

	// Same for a column already at zero: a cleared field would otherwise stay blank forever.
	await shares.nth(0).fill('');
	await expect.element(shares.nth(0)).toHaveValue(0);
});

test('recomputes one criterion row when its maximum changes', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	await page.getByRole('spinbutton', { name: m.rubrics_max_points() }).nth(0).fill('40');

	await vi.waitFor(() => {
		const [correctness, design] = criterionRows();
		expect([0, 1, 2, 3].map((column) => badgeText(correctness, column))).toEqual([
			'0 / 40',
			'16 / 40',
			'32 / 40',
			'40 / 40'
		]);
		expect(badgeText(design, 2)).toBe('8 / 10');
	});
});

test('edits a descriptor through a cell named by its criterion and level', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	const cell = page.getByRole('textbox', {
		name: m.rubrics_matrix_descriptor({ criterion: 'Design', level: 'Meets' })
	});
	await cell.fill('Responsibilities are separated cleanly.');
	await expect.element(cell).toHaveValue('Responsibilities are separated cleanly.');
	expect(document.querySelectorAll('[role="dialog"]')).toHaveLength(0);
});

test('opens the phrase drawer of one criterion, adds a phrase, and edits it without an ownership warning', async () => {
	const warnings: unknown[][] = [];
	const consoleWarn = vi.spyOn(console, 'warn').mockImplementation((...args: unknown[]) => {
		warnings.push(args);
	});

	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	const toggle = page.getByRole('button', {
		name: m.rubrics_matrix_phrases_toggle({ criterion: 'Correctness' })
	});
	await expect.element(toggle).toHaveAttribute('aria-expanded', 'false');
	await toggle.click();
	await expect.element(toggle).toHaveAttribute('aria-expanded', 'true');

	const drawer = document.getElementById('matrix-phrases-correctness')!;
	expect(drawer.textContent).toContain(m.rubrics_no_phrases());
	expect(document.getElementById('matrix-phrases-design')).toBeNull();

	await page.getByRole('button', { name: m.rubrics_add_phrase() }).click();

	let textarea: HTMLTextAreaElement | null = null;
	await vi.waitFor(() => {
		textarea = drawer.querySelector<HTMLTextAreaElement>('[data-phrase-id] textarea');
		expect(textarea).not.toBeNull();
		expect(document.activeElement).toBe(textarea);
	});

	/**
	 * Drives real edits through the production RubricMatrixEditor ->
	 * RubricPhraseEditor hop (the same one this criterion's added phrase just
	 * rendered), proving the ownership_invalid_mutation warning documented at
	 * https://svelte.dev/e/ownership_invalid_mutation does not fire in production.
	 */
	await userEvent.fill(textarea!, 'Handles the empty graph case explicitly.');
	await expect.element(textarea!).toHaveValue('Handles the empty graph case explicitly.');

	const toneSelect = drawer.querySelector<HTMLSelectElement>('select')!;
	await userEvent.selectOptions(toneSelect, m.rubrics_tone_improve());
	await expect.poll(() => toneSelect.value).toBe('improve');

	const ownershipWarnings = warnings.filter((args) =>
		args.some((arg) => typeof arg === 'string' && arg.includes('ownership_invalid_mutation'))
	);
	expect(ownershipWarnings).toEqual([]);
	expect(consoleWarn).not.toHaveBeenCalled();

	consoleWarn.mockRestore();
});

test('moves focus to the adjacent level name after removing a column', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness);

	document
		.querySelector('[data-matrix-column-id="developing"]')!
		.closest('th')!
		.querySelector<HTMLButtonElement>(`button[title="${m.rubrics_matrix_remove_column()}"]`)!
		.click();

	await vi.waitFor(() => {
		expect(document.querySelector('[data-matrix-column-id="developing"]')).toBeNull();
		expect(document.activeElement).toBe(document.querySelector('[data-matrix-column-id="meets"]'));
	});
});

test('marks an empty level name and an empty descriptor inside the grid itself', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness, { languages: ['en'] });

	await page.getByRole('textbox', { name: m.rubrics_matrix_level_name() }).nth(0).fill('');
	await page
		.getByRole('textbox', {
			name: m.rubrics_matrix_descriptor({
				criterion: 'Correctness',
				level: 'Exceeds'
			})
		})
		.fill('');

	await vi.waitFor(() => {
		expect(document.querySelector('[data-matrix-column-id="not-yet"]')!.className).toContain(
			'ring-error-500'
		);
		const descriptorError = document.getElementById('matrix-level-correctness-exceeds-error');
		expect(descriptorError?.textContent?.trim()).toBe(m.rubrics_validation_localized_required());
	});
});

test('stacks a levels card above criterion cards on a narrow viewport', async () => {
	await page.viewport(...MOBILE);
	await render(RubricMatrixEditorTestHarness);

	await expect
		.element(page.getByRole('heading', { name: m.rubrics_matrix_levels() }))
		.toBeVisible();
	expect(document.querySelector('table')).toBeNull();

	await page.getByRole('spinbutton', { name: m.rubrics_matrix_fraction() }).nth(2).fill('50');

	const correctness = document.querySelector<HTMLElement>('[data-category-id="correctness"]')!;
	await vi.waitFor(() => {
		const badges = [...correctness.querySelectorAll('span.font-display')].map((span) =>
			span.textContent!.trim()
		);
		expect(badges).toContain('10 / 20');
	});
});

/**
 * The viewport cookie writes `narrow` for anything under 1024px, so the client must keep the
 * stacked cards the server rendered for a 900px window. The companion SSR test pins the other half.
 */
test('keeps the server-chosen stack between the md and lg breakpoints', async () => {
	await page.viewport(900, 900);
	await render(RubricMatrixEditorTestHarness, { viewportHint: 'narrow' });

	expect(document.querySelector('table')).toBeNull();
	await expect
		.element(page.getByRole('heading', { name: m.rubrics_matrix_levels() }))
		.toBeVisible();
});

test('keeps read-only fields reachable instead of disabling them', async () => {
	await page.viewport(...DESKTOP);
	await render(RubricMatrixEditorTestHarness, { isTeacher: false });

	const descriptor = page.getByRole('textbox', {
		name: m.rubrics_matrix_descriptor({ criterion: 'Design', level: 'Meets' })
	});
	const element = (await descriptor.element()) as HTMLTextAreaElement;
	expect(element.readOnly).toBe(true);
	expect(element.disabled).toBe(false);
	element.focus();
	expect(document.activeElement).toBe(element);

	expect(document.querySelectorAll('[data-rubric-add-category]')).toHaveLength(0);
	expect(
		document.querySelectorAll(`button[title="${m.rubrics_matrix_remove_column()}"]`)
	).toHaveLength(0);
});

test('keeps the only criterion from being removed and reopening the type chooser', async () => {
	await page.viewport(...DESKTOP);
	const rubric = matrixFixture();
	rubric.categories = rubric.categories.slice(0, 1);
	await render(RubricMatrixEditorTestHarness, { rubric });

	await expect
		.element(page.getByRole('button', { name: m.rubrics_remove_category() }))
		.toBeDisabled();

	await page.getByRole('button', { name: m.rubrics_add_category() }).click();

	await expect
		.element(page.getByRole('button', { name: m.rubrics_remove_category() }).nth(0))
		.toBeEnabled();
});
