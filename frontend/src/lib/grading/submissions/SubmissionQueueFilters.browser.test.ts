import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import SubmissionQueueFilters from './SubmissionQueueFilters.svelte';

const staff = [
	{
		userId: 7,
		username: 'andy',
		fullName: 'Andy Assistant',
		role: 'ASSISTANT' as const,
		languages: ['en'],
		feedbackTags: [],
		gradingTags: []
	},
	{
		userId: 8,
		username: 'bella',
		fullName: 'Bella Assistant',
		role: 'ASSISTANT' as const,
		languages: ['en'],
		feedbackTags: [],
		gradingTags: []
	}
];

const props = () => ({
	query: '',
	assignee: 'all',
	status: 'ALL' as const,
	staff,
	claimantIds: [9],
	shown: 3,
	total: 3,
	graderName: (userId: number) => (userId === 9 ? 'Carla Assistant' : String(userId)),
	onQueryChange: vi.fn(),
	onAssigneeChange: vi.fn(),
	onStatusChange: vi.fn()
});

test('filters graders with an editable combobox', async () => {
	const values = props();
	await render(SubmissionQueueFilters, values);

	const grader = page.getByRole('combobox', { name: 'Filter by grader' });
	await grader.click();
	await grader.fill('Bella');
	await expect.element(page.getByRole('option', { name: 'Bella Assistant' })).toBeVisible();
	expect(page.getByRole('option', { name: 'Andy Assistant' }).query()).toBeNull();
	await page.getByRole('option', { name: 'Bella Assistant' }).click();

	expect(values.onAssigneeChange).toHaveBeenCalledWith('8');
});

test('uses a non-editable combobox for statuses', async () => {
	const values = props();
	await render(SubmissionQueueFilters, values);

	const status = page.getByRole('combobox', { name: 'Filter by status' });
	expect((status.element() as HTMLInputElement).readOnly).toBe(true);
	await status.click();
	await expect.element(page.getByRole('option', { name: 'Ready' })).toBeVisible();
	await page.getByRole('option', { name: 'Ready' }).click();

	expect(values.onStatusChange).toHaveBeenCalledWith('READY');
});
