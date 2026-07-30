import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import type {
	ReviewNavbarLiveController,
	WorkspaceNavbarViewModel
} from '$lib/navbar/workspace-navbar';
import ReviewNavbarContent from './ReviewNavbarContent.svelte';

type ReviewNavbarViewModel = Extract<WorkspaceNavbarViewModel, { kind: 'review' }>;

function navbarData(published = false): ReviewNavbarViewModel {
	return {
		kind: 'review',
		studentId: '13',
		studentName: 'Aahil Campbell',
		feedbacksBase: '/test/feedbacks',
		documents: [],
		currentDocument: {
			id: 'round-1',
			title: 'Round 1 feedback',
			sharedWithStudent: published,
			updatedAtMillis: Date.UTC(2026, 6, 15)
		},
		hasMoreDocuments: false,
		documentsLoading: false,
		documentsLoadError: false,
		canUndo: false,
		canRedo: false
	};
}

function liveController(data: ReviewNavbarViewModel) {
	const email = vi.fn();
	const changePublication = vi.fn();
	const controller: ReviewNavbarLiveController = {
		...data,
		switchStudent: vi.fn(),
		email,
		changePublication,
		undo: vi.fn(),
		redo: vi.fn(),
		loadMoreDocuments: vi.fn()
	};
	return { controller, email, changePublication };
}

test('offers email and publication as direct compact actions', async () => {
	await page.viewport(320, 640);
	const data = navbarData();
	const { controller, email, changePublication } = liveController(data);
	await render(ReviewNavbarContent, {
		props: { data, controller, part: 'tools' }
	});

	const emailButton = page.getByRole('button', { name: 'Email feedback' });
	const publicationButton = page.getByRole('button', { name: 'Publish feedback' });
	await expect.element(emailButton).toHaveAttribute('aria-label', 'Email feedback');
	await expect.element(publicationButton).toHaveAttribute('aria-pressed', 'false');
	expect(publicationButton.element()).toHaveAttribute('data-publication-status', 'draft');
	await emailButton.hover();
	await expect.element(page.getByText('Email feedback')).toBeVisible();

	await emailButton.click();
	await publicationButton.click();

	expect(email).toHaveBeenCalledOnce();
	expect(changePublication).toHaveBeenCalledWith(true);
	expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth);
});

test('shows the published state as a pressed visibility action', async () => {
	const data = navbarData(true);
	const { controller, changePublication } = liveController(data);
	await render(ReviewNavbarContent, {
		props: { data, controller, part: 'tools' }
	});

	const publicationButton = page.getByRole('button', { name: 'Unpublish feedback' });
	await expect.element(publicationButton).toHaveAttribute('aria-pressed', 'true');
	expect(publicationButton.element()).toHaveAttribute('data-publication-status', 'published');
	expect(publicationButton.element().querySelectorAll('svg')).toHaveLength(1);

	await publicationButton.click();
	expect(changePublication).toHaveBeenCalledWith(false);
});
