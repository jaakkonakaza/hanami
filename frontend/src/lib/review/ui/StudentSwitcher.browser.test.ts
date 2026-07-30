import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import StudentSwitcherStoryHarness from './StudentSwitcherStoryHarness.svelte';
import {
	MAX_STUDENT_SEARCH_LIMIT,
	MAX_STUDENT_SEARCH_QUERY_CHARS
} from '$lib/course/student-search';

test('offers the bulk action only when it can load the complete roster', async () => {
	await render(StudentSwitcherStoryHarness, {
		props: { total: MAX_STUDENT_SEARCH_LIMIT }
	});

	await expect
		.element(page.getByRole('combobox', { name: 'Search students' }))
		.toHaveAttribute('maxlength', String(MAX_STUDENT_SEARCH_QUERY_CHARS));
	await expect
		.element(page.getByRole('button', { name: /Show all 1,?000 students/ }))
		.toBeInTheDocument();
});

test('directs oversized rosters to search instead of promising to show all', async () => {
	await render(StudentSwitcherStoryHarness, {
		props: { total: MAX_STUDENT_SEARCH_LIMIT + 1 }
	});

	await expect.element(page.getByRole('button', { name: /Show all/ })).not.toBeInTheDocument();
	await expect
		.element(page.getByText('Search to find students outside the loaded list.'))
		.toBeInTheDocument();
});

test('switches from students to the current student documents', async () => {
	await render(StudentSwitcherStoryHarness, { props: { withReturnFocus: true } });

	const documentsTab = page.getByRole('radio', { name: 'Documents' });
	await page.getByText('Documents', { exact: true }).click();
	await expect.element(page.getByText('Round 1 feedback', { exact: true })).toBeInTheDocument();
	await expect
		.element(page.getByRole('link', { name: /Round 1 feedback/ }))
		.toHaveAttribute('href', '/cs101/feedbacks/round-1');
	await expect
		.element(page.getByRole('link', { name: 'New document' }))
		.toHaveAttribute('href', '/cs101/feedbacks/new?student=42');
	await expect.element(documentsTab).toHaveFocus();

	const studentsTab = page.getByRole('radio', { name: 'Students' });
	await page.getByText('Students', { exact: true }).click();
	await expect.element(page.getByRole('combobox', { name: 'Search students' })).toBeVisible();
	await expect.element(studentsTab).toHaveFocus();
});
