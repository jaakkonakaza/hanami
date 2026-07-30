import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import type { WorkspaceNavbarViewModel } from '$lib/navbar/workspace-navbar';
import ReviewNavbarContent from './ReviewNavbarContent.svelte';

type ReviewNavbarViewModel = Extract<WorkspaceNavbarViewModel, { kind: 'review' }>;

function navbarData(overrides: Partial<ReviewNavbarViewModel> = {}): ReviewNavbarViewModel {
	return {
		kind: 'review',
		studentId: '13',
		studentName: 'Aahil Campbell',
		feedbacksBase: '/test/feedbacks',
		documents: [
			{
				id: 'round-1',
				studentId: 13,
				student: null,
				title: 'Round 1 feedback',
				commentCount: 4,
				sharedWithStudent: false,
				updatedAtMillis: Date.UTC(2026, 6, 15)
			}
		],
		currentDocument: {
			id: 'round-1',
			title: 'Round 1 feedback',
			sharedWithStudent: false,
			updatedAtMillis: Date.UTC(2026, 6, 15)
		},
		hasMoreDocuments: false,
		documentsLoading: false,
		documentsLoadError: false,
		canUndo: false,
		canRedo: false,
		...overrides
	};
}

describe('ReviewNavbarContent SSR', () => {
	it('renders the complete review context with the canonical switcher', async () => {
		const data = navbarData();
		const actions = (
			await render(ReviewNavbarContent, {
				props: { data, controller: null, part: 'actions' }
			})
		).body;
		const tools = (
			await render(ReviewNavbarContent, {
				props: { data, controller: null, part: 'tools' }
			})
		).body;

		expect(actions).toContain('data-review-navbar="actions"');
		expect(actions).toContain('data-navbar-combobox');
		expect(actions).toContain('Aahil Campbell');
		expect(actions).toContain('Round 1 feedback');
		expect(actions).toContain('New document');
		expect(actions).toContain('4 comments');
		expect(tools).toContain('data-review-navbar="tools"');
		expect(tools).toContain('data-publication-status="draft"');
	});

	it('labels the selected new-document route before the live controller connects', async () => {
		const data = navbarData({
			currentDocument: {
				id: null,
				title: '',
				sharedWithStudent: false,
				updatedAtMillis: null
			}
		});
		const actions = (
			await render(ReviewNavbarContent, {
				props: { data, controller: null, part: 'actions' }
			})
		).body;

		expect(actions).toContain('value="New document"');
		expect(actions).not.toContain('value="Untitled"');
	});

	it('keeps the mobile title to the student identity', async () => {
		const mobileTitle = (
			await render(ReviewNavbarContent, {
				props: { data: navbarData(), controller: null, part: 'mobile-title' }
			})
		).body;

		expect(mobileTitle).toContain('Aahil Campbell');
		expect(mobileTitle).not.toContain('Round 1 feedback');
		expect(mobileTitle).not.toContain('New document');
	});
});
