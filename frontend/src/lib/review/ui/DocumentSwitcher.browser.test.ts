import { afterEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { ReviewDocumentSummary } from '$lib/review/review-workspace';

const { goto } = vi.hoisted(() => ({ goto: vi.fn() }));

vi.mock('$app/navigation', () => ({ goto }));

import DocumentSwitcher from './DocumentSwitcher.svelte';

afterEach(() => {
	delete document.documentElement.dataset.mode;
});

const documents: ReviewDocumentSummary[] = [
	{
		id: 'review-1',
		studentId: 42,
		student: null,
		title: 'Week 1 feedback',
		commentCount: 4,
		sharedWithStudent: false,
		updatedAtMillis: Date.UTC(2026, 6, 15)
	},
	{
		id: 'review-2',
		studentId: 42,
		student: null,
		title: 'Final project',
		commentCount: 11,
		sharedWithStudent: false,
		updatedAtMillis: Date.UTC(2026, 6, 17)
	}
];

test('keeps document metadata and the new document action in the combobox', async () => {
	document.documentElement.dataset.mode = 'dark';
	await render(DocumentSwitcher, {
		props: {
			documents,
			currentId: 'review-1',
			currentTitle: 'Revised week 1 feedback',
			currentShared: true,
			currentUpdatedAtMillis: Date.UTC(2026, 6, 16),
			feedbacksBase: '/test-course/feedbacks',
			studentId: '42'
		}
	});

	const input = page.getByRole('combobox', { name: 'Documents' });
	await expect.element(input).toHaveClass(/dark:text-surface-950!/);
	const toggle = document.querySelector<HTMLElement>('[data-navbar-combobox-toggle]');
	expect(toggle).not.toBeNull();
	expect(toggle).toHaveClass('size-3.5', 'text-surface-700');
	const trigger = toggle!.closest('button');
	expect(trigger).not.toBeNull();
	const triggerRect = trigger!.getBoundingClientRect();
	expect(Number.parseFloat(getComputedStyle(input.element()).paddingRight)).toBeGreaterThanOrEqual(
		triggerRect.width
	);
	const darkTextReference = document.createElement('span');
	darkTextReference.className = 'text-surface-950';
	document.body.append(darkTextReference);
	expect(getComputedStyle(input.element()).color).toBe(getComputedStyle(darkTextReference).color);
	darkTextReference.remove();
	await input.click();
	await expect.element(page.getByText('Revised week 1 feedback', { exact: true })).toBeVisible();
	await expect.element(page.getByText('Jul 16, 2026')).toBeVisible();
	await expect.element(page.getByText('4 comments')).toBeVisible();
	await expect.element(page.getByText('Published')).toBeVisible();
	await expect.element(page.getByText('11 comments')).toBeVisible();
	await expect.element(page.getByText('Draft')).toBeVisible();

	await page.getByRole('option', { name: 'New document' }).click();
	expect(goto).toHaveBeenCalledWith('/test-course/feedbacks/new?student=42');
});

test('keeps the current document injected while loading subsequent pages', async () => {
	const onloadMore = vi.fn();
	await render(DocumentSwitcher, {
		props: {
			documents: [documents[1]],
			currentId: 'review-unlisted',
			currentTitle: 'Current unlisted feedback',
			currentShared: false,
			currentUpdatedAtMillis: Date.UTC(2026, 6, 18),
			feedbacksBase: '/test-course/feedbacks',
			studentId: '42',
			hasMore: true,
			onloadMore
		}
	});

	const loadMore = page.getByRole('button', { name: 'Load more documents' });
	loadMore.element().focus();
	await expect.element(loadMore).toHaveFocus();
	await userEvent.keyboard('{Enter}');
	expect(onloadMore).toHaveBeenCalledOnce();

	await page.getByRole('combobox', { name: 'Documents' }).click();
	await expect.element(page.getByText('Current unlisted feedback', { exact: true })).toBeVisible();
	const listbox = page.getByRole('listbox');
	await expect.element(listbox).toBeVisible();
	expect(listbox.element().querySelector('button')).toBeNull();
});
