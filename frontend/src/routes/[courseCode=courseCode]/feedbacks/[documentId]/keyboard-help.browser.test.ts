import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { Week } from '$lib/course/model/progress';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import ReviewPageStateHarness from './ReviewPageStateHarness.svelte';
import { reviewCourse, reviewPageData } from './test-fixtures';
const mocks = vi.hoisted(() => {
	const command = () => Object.assign(vi.fn(), { pending: 0 });
	return {
		getSubmissionFiles: vi.fn(),
		saveStudentDocument: command(),
		previewFeedbackEmail: command(),
		sendFeedbackEmail: command()
	};
});

vi.mock(import('$lib/review/review.remote'), () => ({
	getSubmissionFiles: mocks.getSubmissionFiles
}));
vi.mock(import('$lib/review/save.remote'), () => ({
	saveStudentDocument: mocks.saveStudentDocument
}));
vi.mock(import('$lib/review/email.remote'), () => ({
	previewFeedbackEmail: mocks.previewFeedbackEmail,
	sendFeedbackEmail: mocks.sendFeedbackEmail
}));

const weeks: Week[] = [
	{
		name: { en: 'Round 1', fi: 'Kierros 1' },
		rawName: 'Round 1',
		id: 1,
		points: 7,
		maxPoints: 10,
		modules: ['pack'],
		assignments: [
			{
				id: 99,
				name: { en: 'Task B', fi: 'Tehtävä B' },
				moduleName: 'pack',
				submittableFileNames: ['functions.py'],
				points: 7,
				maxPoints: 10,
				submissionCount: 1,
				submissionsWithPoints: [{ id: 5002, submissionTime: '2025-07-22T10:00:00Z', grade: 7 }],
				bestSubmissionId: 5002
			}
		],
		moduleFiles: {
			pack: [{ filename: 'functions.py', exerciseId: 99, submissionId: 5002 }]
		}
	}
];

const pageData = () =>
	reviewPageData({
		course: reviewCourse(79),
		lang: 'en',
		weeksRegion: streamedRegionOf(weeks),
		studentWeeksRegion: streamedRegionOf(weeks),
		studentId: '42',
		studentNameRegion: streamedRegionOf<string | null>('Test Student'),
		columnLeftPercent: 20,
		documentData: {
			document: {
				studentId: '42',
				title: 'Feedback',
				sharedWithStudent: false,
				blocks: [],
				fileAnnotations: {}
			},
			documentId: '1',
			updatedAtMillis: null
		},
		documentsRegion: streamedRegionOf({ items: [], nextCursor: null })
	});

beforeEach(async () => {
	await page.viewport(1280, 800);
	vi.clearAllMocks();
	localStorage.clear();
	mocks.saveStudentDocument.mockResolvedValue({ success: true, documentId: 1 });
});

test('"?" opens the grouped shortcuts overlay and Escape closes it', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();

	await userEvent.keyboard('?');
	await expect.element(page.getByRole('dialog')).toBeInTheDocument();
	await expect.element(page.getByText('Navigation')).toBeInTheDocument();
	await expect.element(page.getByText('Switch student')).toBeInTheDocument();
	await expect.element(page.getByText('Go to file', { exact: true })).toBeInTheDocument();
	await expect.element(page.getByText('Move block up or down')).toBeInTheDocument();

	await userEvent.keyboard('{Escape}');
	await vi.waitFor(() =>
		expect(document.querySelector('[role="dialog"]:not([hidden])')).toBeNull()
	);
});

test('the go-to-file shortcut opens the palette and "/" focuses the filter', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();

	window.dispatchEvent(new KeyboardEvent('keydown', { key: 'p', metaKey: true }));
	await expect.element(page.getByPlaceholder('Go to file…')).toBeInTheDocument();
	await userEvent.keyboard('{Escape}');
	await vi.waitFor(() =>
		expect(document.querySelector('[role="dialog"]:not([hidden])')).toBeNull()
	);

	await userEvent.keyboard('/');
	await vi.waitFor(() =>
		expect(document.activeElement).toBe(document.getElementById('composer-file-filter'))
	);
});
