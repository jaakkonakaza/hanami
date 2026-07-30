import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import type { GradingQueue } from '$lib/grading/queue';
import GradingSubmissionsPageTestHarness from './GradingSubmissionsPageTestHarness.svelte';

function queue(overrides: Partial<GradingQueue> = {}): GradingQueue {
	return {
		exerciseId: 8,
		exerciseName: 'Exercise',
		exerciseMaxPoints: 10,
		entries: [],
		summary: { total: 75, unassigned: 75, draft: 0, ready: 0, sent: 0 },
		filteredTotal: 0,
		graderUserIds: [],
		previousCursor: null,
		nextCursor: null,
		...overrides
	};
}

const course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	role: 'TEACHER' as const
};

test('keeps global filters visible when the current query has zero matches', async () => {
	await render(GradingSubmissionsPageTestHarness, {
		data: {
			course,
			lang: 'en',
			exerciseOptions: [{ exerciseId: 8, title: 'Exercise' }],
			staff: [],
			exerciseId: 8,
			rubricMaxPoints: 10,
			queue: queue()
		}
	});

	await expect.element(page.getByPlaceholder('Search students')).toBeVisible();
	await expect.element(page.getByText('No submissions match these filters.')).toBeVisible();
	await expect
		.element(page.getByText('There are no submissions to assign yet.'))
		.not.toBeInTheDocument();
});

test('keeps a deleted-rubric exercise readable without exposing rubric-dependent mutations', async () => {
	await render(GradingSubmissionsPageTestHarness, {
		data: {
			course,
			lang: 'en',
			exerciseOptions: [{ exerciseId: 8, title: 'Deleted rubric exercise' }],
			staff: [],
			exerciseId: 8,
			rubricMaxPoints: null,
			queue: queue({ summary: { total: 1, unassigned: 0, draft: 0, ready: 0, sent: 1 } })
		}
	});

	await expect.element(page.getByText('This assignment does not have a rubric yet.')).toBeVisible();
	expect(document.body.textContent).not.toContain('Auto-assign');
	expect(document.body.textContent).not.toContain('Send ready');
});
