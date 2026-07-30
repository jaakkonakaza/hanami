import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import StaffFeedbackPageStoryHarness from './StaffFeedbackPageStoryHarness.svelte';
import type { StaffDocumentPageInput } from '$lib/documents/document-page';
import { MAX_STUDENT_SEARCH_QUERY_CHARS } from '$lib/course/student-search';
import { invalidate } from '$app/navigation';

const remoteMocks = vi.hoisted(() => ({
	loadDocumentPage: vi.fn((input: StaffDocumentPageInput) => ({ kind: 'documents', input })),
	getStudentPoints: vi.fn(() => ({ kind: 'points' })),
	deleteStudentDocument: vi.fn(() => ({
		updates: vi.fn(async () => ({ status: 'deleted' as const }))
	}))
}));

const appState = vi.hoisted(() => ({
	url: new URL('http://localhost/cs101/feedbacks'),
	state: {} as Record<string, unknown>
}));

vi.mock(import('$app/navigation'), () => ({
	goto: vi.fn(),
	pushState: vi.fn(),
	invalidate: vi.fn()
}));

vi.mock(import('$app/state'), () => ({
	page: {
		get url() {
			return appState.url;
		},
		get state() {
			return appState.state;
		},
		params: {},
		route: { id: null },
		status: 200,
		error: null,
		data: {},
		form: null
	} as typeof import('$app/state').page
}));

vi.mock('$lib/query/remote-query', () => ({
	refreshRemoteQuery: vi.fn(async (request: { kind: string; input?: { studentId?: number } }) =>
		request.kind === 'documents'
			? {
					items:
						request.input?.studentId === 42
							? [
									{
										id: 'ada-algorithms',
										studentId: 42,
										student: null,
										title: 'Algorithm feedback',
										commentCount: 4,
										sharedWithStudent: true,
										updatedAtMillis: Date.parse('2026-07-16T09:30:00Z')
									}
								]
							: [],
					nextCursor: null
				}
			: { points: 8, maxPoints: 10, difficulties: [] }
	)
}));

vi.mock('$lib/feedback/students.remote', () => ({
	searchStudents: vi.fn(() => ({})),
	deleteStudentDocument: remoteMocks.deleteStudentDocument,
	getStudentPoints: remoteMocks.getStudentPoints,
	newestDocumentId: vi.fn(() => ({}))
}));

vi.mock('$lib/documents/document-pages.remote', () => ({
	loadDocumentPage: remoteMocks.loadDocumentPage
}));

const adaDocument = {
	id: 'ada-algorithms',
	studentId: 42,
	student: null,
	title: 'Algorithm feedback',
	commentCount: 4,
	sharedWithStudent: true,
	updatedAtMillis: Date.parse('2026-07-16T09:30:00Z')
};

beforeEach(async () => {
	vi.clearAllMocks();
	appState.url = new URL('http://localhost/cs101/feedbacks');
	appState.state = {};
	await page.viewport(1280, 800);
});

test('moves focus from search to a student and that student document, then back', async () => {
	await render(StaffFeedbackPageStoryHarness);

	await expect
		.element(page.getByRole('button', { name: 'Student', exact: true }))
		.not.toBeInTheDocument();
	const search = page.getByRole('combobox', { name: 'Search students' });
	await expect.element(search).toHaveAttribute('maxlength', String(MAX_STUDENT_SEARCH_QUERY_CHARS));
	await search.click();
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toHaveAttribute('data-student-id', '42');

	await userEvent.keyboard('{ArrowRight}');
	await expect.element(page.getByRole('link', { name: 'Algorithm feedback' })).toBeVisible();
	expect(document.activeElement).toHaveAttribute('data-document-row-key', 'doc-ada-algorithms');

	await userEvent.keyboard('{ArrowLeft}');
	expect(document.activeElement).toHaveAttribute('data-student-id', '42');

	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toHaveAttribute('data-student-id', '43');
});

test('uses the same focus graph across the mobile pane switch', async () => {
	await page.viewport(390, 844);
	await render(StaffFeedbackPageStoryHarness);

	await page.getByRole('combobox', { name: 'Search students' }).click();
	await userEvent.keyboard('{ArrowDown}{ArrowRight}');
	await expect.element(page.getByRole('link', { name: 'Algorithm feedback' })).toBeVisible();
	expect(document.activeElement).toHaveAttribute('data-document-row-key', 'doc-ada-algorithms');

	await userEvent.keyboard('{ArrowLeft}');
	await expect.element(page.getByRole('option', { name: /Ada Lovelace/ })).toBeVisible();
	expect(document.activeElement).toHaveAttribute('data-student-id', '42');
});

test('resets the server page for sort changes and forwards the opaque load-more cursor', async () => {
	await render(StaffFeedbackPageStoryHarness, {
		props: { documentNextCursor: 'opaque-next' }
	});

	await page.getByRole('button', { name: 'Load more documents' }).click();
	await vi.waitFor(() =>
		expect(remoteMocks.loadDocumentPage).toHaveBeenCalledWith({
			courseId: 7,
			sort: 'modified',
			direction: 'desc',
			cursor: 'opaque-next'
		})
	);

	await page.getByRole('button', { name: 'Title', exact: true }).click();
	await vi.waitFor(() =>
		expect(remoteMocks.loadDocumentPage).toHaveBeenCalledWith({
			courseId: 7,
			sort: 'title',
			direction: 'asc'
		})
	);
});

test('keeps the URL-seeded student filter while the roster is streaming', async () => {
	appState.url = new URL('http://localhost/cs101/feedbacks?student=42');
	await render(StaffFeedbackPageStoryHarness, {
		props: { rosterPending: true, documents: [adaDocument] }
	});

	await expect.element(page.getByRole('link', { name: 'Algorithm feedback' })).toBeVisible();
	expect(remoteMocks.loadDocumentPage).not.toHaveBeenCalled();
});

test('keeps the URL-seeded filter when the roster cannot resolve the student', async () => {
	appState.url = new URL('http://localhost/cs101/feedbacks?student=42');
	await render(StaffFeedbackPageStoryHarness, {
		props: { students: [], documents: [adaDocument] }
	});

	await expect.element(page.getByRole('link', { name: 'Algorithm feedback' })).toBeVisible();
	expect(remoteMocks.loadDocumentPage).not.toHaveBeenCalled();
});

test('shows the resolved student name when the student is outside the visible roster page', async () => {
	appState.url = new URL('http://localhost/cs101/feedbacks?student=597');
	await render(StaffFeedbackPageStoryHarness, {
		props: {
			students: [],
			documents: [
				{
					...adaDocument,
					studentId: 597,
					student: {
						id: 597,
						username: 'student597',
						fullName: 'Student 597',
						tagSlugs: [],
						participantPageUrl: 'https://plus.example.test/participants/597'
					}
				}
			]
		}
	});

	await expect.element(page.getByRole('button', { name: 'Student 597' })).toBeVisible();
	await expect.element(page.getByText('597', { exact: true })).not.toBeInTheDocument();
	await expect.element(page.getByText('Student 597', { exact: true }).last()).toBeVisible();
	expect(remoteMocks.getStudentPoints).toHaveBeenCalledWith({ courseId: 7, studentId: 597 });
});

test('removes a deleted document locally without re-streaming the workspace', async () => {
	await render(StaffFeedbackPageStoryHarness);

	await expect.element(page.getByRole('link', { name: 'Algorithm feedback' })).toBeVisible();
	await page.getByRole('link', { name: 'Algorithm feedback' }).hover();
	await page.getByRole('button', { name: 'Delete document' }).first().click();
	await page.getByRole('button', { name: 'Delete', exact: true }).click();

	await expect
		.element(page.getByRole('link', { name: 'Algorithm feedback' }))
		.not.toBeInTheDocument();
	await expect.element(page.getByRole('link', { name: 'Week 3 notes' })).toBeVisible();
	expect(remoteMocks.deleteStudentDocument).toHaveBeenCalled();
	expect(vi.mocked(invalidate)).not.toHaveBeenCalled();
});

test('scrolls the page region to the focused row on phones', async () => {
	await page.viewport(390, 844);
	const documents = Array.from({ length: 30 }, (_, index) => ({
		id: `doc-${String(index + 1).padStart(2, '0')}`,
		studentId: 42 + (index % 3),
		student: null,
		title: `Document ${String(index + 1).padStart(2, '0')}`,
		commentCount: index,
		sharedWithStudent: false,
		updatedAtMillis: Date.parse('2026-07-16T09:30:00Z') - index * 60_000
	}));
	await render(StaffFeedbackPageStoryHarness, {
		props: { documents, regionHeight: 560 }
	});

	(page.getByRole('radio', { name: 'Documents' }).element() as HTMLInputElement).click();
	await expect.element(page.getByRole('link', { name: 'Document 01' })).toBeVisible();

	const region = document.querySelector<HTMLElement>('[data-scroll-region]')!;
	expect(region.scrollTop).toBe(0);
	(page.getByRole('link', { name: 'Document 01' }).element() as HTMLElement).focus();
	await userEvent.keyboard('{End}');

	await vi.waitFor(() => expect(region.scrollTop).toBeGreaterThan(0));
	expect(document.activeElement).toHaveAttribute('data-document-row-key', 'doc-doc-30');
});

test('keeps the document table header inset and opaque in its desktop scroll region', async () => {
	const documents = Array.from({ length: 30 }, (_, index) => ({
		id: `doc-${String(index + 1).padStart(2, '0')}`,
		studentId: 42 + (index % 3),
		student: null,
		title: `Document ${String(index + 1).padStart(2, '0')}`,
		commentCount: index,
		sharedWithStudent: false,
		updatedAtMillis: Date.parse('2026-07-16T09:30:00Z') - index * 60_000
	}));
	await render(StaffFeedbackPageStoryHarness, {
		props: { documents, regionHeight: 560 }
	});

	const table = page.getByRole('table').element() as HTMLTableElement;
	const scrollRegion = table.closest<HTMLElement>('[data-scroll-region]');
	const header = table.querySelector('thead');
	const headers = table.querySelectorAll('th');
	const spacer = table.querySelector<HTMLElement>('[data-table-header-spacer]');

	expect(scrollRegion).not.toBeNull();
	expect(getComputedStyle(header!).position).toBe('sticky');
	expect(getComputedStyle(header!).top).toBe('0px');
	expect(getComputedStyle(headers[1]!).borderTopLeftRadius).not.toBe('0px');
	expect(getComputedStyle(headers[4]!).borderTopRightRadius).not.toBe('0px');
	expect(getComputedStyle(spacer!).backgroundColor).not.toBe('rgba(0, 0, 0, 0)');

	scrollRegion!.scrollTop = 100;

	await expect
		.poll(() => header!.getBoundingClientRect().top)
		.toBeCloseTo(scrollRegion!.getBoundingClientRect().top, 0);
	const spacerRect = spacer!.getBoundingClientRect();
	expect(
		document.elementFromPoint(
			spacerRect.left + spacerRect.width / 2,
			spacerRect.top + spacerRect.height / 2
		)
	).toBe(spacer);
});
