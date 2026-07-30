import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import type { GradingQueue } from '$lib/grading/queue';
import SubmissionQueueTable from './SubmissionQueueTable.svelte';

const row: GradingQueue['entries'][number] = {
	studentId: 7,
	submissionId: 5002,
	submissionTime: '2026-07-20T10:00:00Z',
	autoGrade: 80,
	submissionTags: [],
	languageTags: [],
	claimedTagSlugs: [],
	assessmentStatus: 'READY',
	assessmentPoints: 8,
	graderUserId: null,
	members: [],
	assigneeUserId: 3,
	gradingMode: 'MANUAL'
};

const props = (readOnly: boolean) => ({
	rows: [row],
	aplusMaxPoints: 100,
	rubricMaxPoints: 10,
	assigneeOptions: [
		{ value: 'unassigned', label: 'Unassigned' },
		{ value: '3', label: 'Greta Assistant' }
	],
	assigneeByStudent: { 7: 3 },
	sendingIds: {},
	sendingAll: false,
	sortKey: 'students' as const,
	sortDirection: 'asc' as const,
	activeSortKey: 'students' as const,
	reviewHref: () => '/course/grading/1?student=7',
	claimedTagsOf: () => [],
	graderName: () => 'Greta Assistant',
	onAssigneeChange: vi.fn(),
	onSend: vi.fn(),
	onSort: vi.fn(),
	onSortFocus: vi.fn(),
	readOnly
});

test('a read-only viewer sees the assignee as text with no way to change or send it', async () => {
	await page.viewport(1280, 800);
	const { onAssigneeChange, onSend, ...rest } = props(true);
	await render(SubmissionQueueTable, { ...rest, onAssigneeChange, onSend });

	// The assignment still has to be legible, just not editable.
	await expect.element(page.getByText('Greta Assistant')).toBeVisible();
	expect(document.querySelectorAll('[data-scope="combobox"]')).toHaveLength(0);
	expect(document.body.textContent).not.toContain('Send');
	// The review link is not a mutation, so it stays.
	await expect.element(page.getByRole('link', { name: /Open grading/ })).toBeVisible();
	expect(onAssigneeChange).not.toHaveBeenCalled();
	expect(onSend).not.toHaveBeenCalled();
});

test('does not invent a zero rubric maximum after the current rubric was deleted', async () => {
	await page.viewport(1280, 800);
	await render(SubmissionQueueTable, { ...props(true), rubricMaxPoints: null });

	const unknownMaximum = document.querySelector('[title="Rubric maximum unavailable"]');
	expect(unknownMaximum?.textContent).toBe('/?');
	expect(document.body.textContent).not.toContain('/0');
});

test('disables mutations and sorting while the queue is being reconciled', async () => {
	await page.viewport(1280, 800);
	await render(SubmissionQueueTable, { ...props(false), busy: true });

	await expect.element(page.getByRole('button', { name: /Send/ })).toBeDisabled();
	for (const header of document.querySelectorAll<HTMLButtonElement>('[data-table-sort-header]')) {
		expect(header.disabled).toBe(true);
	}
});

test('shows context labels for every submission value on mobile', async () => {
	await page.viewport(390, 844);
	await render(SubmissionQueueTable, props(true));

	const cells = document.querySelectorAll<HTMLElement>('[data-submission-cell]');
	expect(cells).toHaveLength(6);
	for (const cell of cells) {
		const label = cell.querySelector<HTMLElement>('span.md\\:hidden');
		expect(label?.textContent?.trim()).toBeTruthy();
		expect(getComputedStyle(label!).display).toBe('block');
	}
	expect(page.getByRole('table').element().getBoundingClientRect().width).toBeLessThanOrEqual(
		window.innerWidth
	);
});

test('keeps the desktop header inset and opaque while submissions scroll underneath', async () => {
	await page.viewport(1280, 800);
	const rows = Array.from({ length: 16 }, (_, index) => ({
		...row,
		studentId: index + 1,
		submissionId: 5002 + index
	}));
	await render(SubmissionQueueTable, { ...props(true), rows });

	const table = page.getByRole('table').element() as HTMLTableElement;
	const wrapper = table.parentElement;
	const header = table.querySelector('thead');
	const headers = table.querySelectorAll('th');
	const spacer = table.querySelector<HTMLElement>('[data-table-header-spacer]');
	const scrollRegion = document.createElement('div');
	scrollRegion.className = 'h-52 overflow-y-auto';
	wrapper!.before(scrollRegion);
	scrollRegion.append(wrapper!);

	expect(getComputedStyle(wrapper!).overflow).toBe('clip');
	expect(getComputedStyle(header!).position).toBe('sticky');
	expect(getComputedStyle(header!).top).toBe('0px');
	expect(getComputedStyle(headers[1]!).borderTopLeftRadius).not.toBe('0px');
	expect(getComputedStyle(headers[6]!).borderTopRightRadius).not.toBe('0px');
	expect(getComputedStyle(spacer!).backgroundColor).not.toBe('rgba(0, 0, 0, 0)');

	scrollRegion.scrollTop = 100;

	await expect
		.poll(() => header!.getBoundingClientRect().top)
		.toBeCloseTo(scrollRegion.getBoundingClientRect().top, 0);
	const spacerRect = spacer!.getBoundingClientRect();
	expect(
		document.elementFromPoint(
			spacerRect.left + spacerRect.width / 2,
			spacerRect.top + spacerRect.height / 2
		)
	).toBe(spacer);
});
