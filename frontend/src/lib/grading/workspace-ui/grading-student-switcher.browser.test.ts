import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { GradingQueueEntry } from '$lib/grading/queue';
import GradingStudentSwitcher from './GradingStudentSwitcher.svelte';

const entry: GradingQueueEntry = {
	studentId: 42,
	submissionId: 501,
	submissionTime: null,
	autoGrade: null,
	submissionTags: [],
	languageTags: [],
	claimedTagSlugs: [],
	assessmentStatus: 'DRAFT',
	assessmentPoints: null,
	graderUserId: null,
	members: [{ id: 42, fullName: 'Test Student' }],
	assigneeUserId: null,
	gradingMode: 'AUTOMATIC'
};

const props = (onSelect: (idx: number) => Promise<boolean>, onclose: () => void) => ({
	entries: [entry],
	currentStudentId: null,
	query: '',
	total: 1,
	summary: { total: 1, unassigned: 1, draft: 1, ready: 0, sent: 0 },
	loading: false,
	onSelect,
	onQueryChange: vi.fn(),
	onLoadMore: vi.fn(),
	onRetrySearch: vi.fn(),
	exerciseName: 'Exercise',
	isTeacher: false,
	sending: false,
	batchResults: null,
	batchError: false,
	onSendReady: vi.fn(),
	onclose
});

test('keeps the switcher open when the current assessment fails to flush', async () => {
	const onSelect = vi.fn(async () => false);
	const onclose = vi.fn();
	await render(GradingStudentSwitcher, { props: props(onSelect, onclose) });

	await page.getByText('Test Student').click();

	expect(onSelect).toHaveBeenCalledWith(42);
	expect(onclose).not.toHaveBeenCalled();
	await expect.element(page.getByText('Test Student')).toBeVisible();
});

test('keeps the switcher visible while the next student is prepared', async () => {
	let finishSelection: (selected: boolean) => void = () => undefined;
	const onSelect = vi.fn(
		() =>
			new Promise<boolean>((resolve) => {
				finishSelection = resolve;
			})
	);
	const onclose = vi.fn();
	await render(GradingStudentSwitcher, { props: props(onSelect, onclose) });

	await page.getByText('Test Student').click();

	expect(onclose).not.toHaveBeenCalled();
	await expect.element(page.getByText('Test Student')).toBeVisible();
	await userEvent.keyboard('{Escape}');
	expect(onclose).not.toHaveBeenCalled();
	finishSelection(true);
	await vi.waitFor(() => expect(onclose).toHaveBeenCalledOnce());
});

test('prepares a student after sustained pointer intent', async () => {
	const onPrepare = vi.fn();
	await render(GradingStudentSwitcher, {
		props: {
			...props(
				vi.fn(async () => true),
				vi.fn()
			),
			onPrepare
		}
	});

	await page.getByRole('option', { name: /Test Student/ }).hover();

	await vi.waitFor(() => expect(onPrepare).toHaveBeenCalledWith(42));
});
