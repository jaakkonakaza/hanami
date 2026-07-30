import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { Week } from '$lib/course/model/progress';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import ReviewPageStateHarness from './ReviewPageStateHarness.svelte';
import { highlightedCodeLines, reviewCourse, reviewPageData } from './test-fixtures';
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
		points: 12,
		maxPoints: 20,
		modules: ['pack'],
		assignments: [
			{
				id: 96,
				name: { en: 'Task A', fi: 'Tehtävä A' },
				moduleName: 'pack',
				submittableFileNames: ['functions.py'],
				points: 5,
				maxPoints: 10,
				submissionCount: 1,
				submissionsWithPoints: [{ id: 5001, submissionTime: '2025-07-20T10:00:00Z', grade: 5 }],
				bestSubmissionId: 5001
			},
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
	},
	{
		name: { en: 'Round 2', fi: 'Kierros 2' },
		rawName: 'Round 2',
		id: 2,
		points: 3,
		maxPoints: 10,
		modules: ['solo'],
		assignments: [
			{
				id: 120,
				name: { en: 'Quest', fi: 'Retki' },
				moduleName: 'solo',
				submittableFileNames: ['quest.py'],
				points: 3,
				maxPoints: 10,
				submissionCount: 1,
				submissionsWithPoints: [{ id: 6001, submissionTime: '2025-07-25T09:00:00Z', grade: 3 }],
				bestSubmissionId: 6001
			}
		],
		moduleFiles: {
			solo: [{ filename: 'quest.py', exerciseId: 120, submissionId: 6001 }]
		}
	},
	{
		name: { en: 'Round 3', fi: 'Kierros 3' },
		rawName: 'Round 3',
		id: 3,
		points: 0,
		maxPoints: 10,
		modules: ['empty'],
		assignments: [
			{
				id: 130,
				name: { en: 'Later', fi: 'Myöhemmin' },
				moduleName: 'empty',
				submittableFileNames: ['later.py'],
				points: 0,
				maxPoints: 10,
				submissionCount: 0,
				submissionsWithPoints: [],
				bestSubmissionId: null
			}
		],
		moduleFiles: { empty: [] }
	}
];

const pageData = () =>
	reviewPageData({
		course: reviewCourse(77),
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

const SETTINGS_KEY = 'hanami:tree-settings';

beforeEach(async () => {
	await page.viewport(1280, 800);
	vi.clearAllMocks();
	localStorage.clear();
	mocks.getSubmissionFiles.mockImplementation(
		async (input: { weekId: number; module: string; exerciseId: number; submissionId: number }) => {
			const filename = input.module === 'pack' ? 'functions.py' : 'quest.py';
			const ref = {
				weekId: input.weekId,
				module: input.module,
				filename,
				exerciseId: input.exerciseId,
				submissionId: input.submissionId
			};
			return [
				{
					key: `${input.weekId}/${input.module}/${filename}@${input.exerciseId}:${input.submissionId}`,
					ref,
					filename,
					submissionTime: '2025-07-20T10:00:00Z',
					grade: 5,
					maxPoints: 10,
					submissionHtmlUrl: 'https://aplus.example/ex',
					submissionTags: [],
					code: highlightedCodeLines([`# ${filename} of exercise ${input.exerciseId}`]),
					unchangedLines: []
				}
			];
		}
	);
	mocks.saveStudentDocument.mockResolvedValue({ success: true, documentId: 1 });
});

const openQuestFile = async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 2')).toBeInTheDocument();
	await page.getByText('Kierros 2').click();
	await page.getByText('solo').click();
	await page.getByText('quest.py', { exact: true }).click();
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(1));
};

const weekRowOrder = () =>
	Array.from(document.querySelectorAll('[role="treeitem"]'))
		.map((el) => el.textContent ?? '')
		.filter((text) => text.includes('Kierros'))
		.map((text) => text.match(/Kierros \d/)![0]);

const functionsRows = () => page.getByText('functions.py', { exact: true });

const segmentedGroup = (label: string) =>
	Array.from(
		document.querySelectorAll<HTMLElement>('[data-scope="radio-group"][data-part="root"]')
	).find((group) => group.querySelector('[data-part="label"]')?.textContent?.trim() === label);

const selectSegment = (groupLabel: string, value: string) => {
	segmentedGroup(groupLabel)
		?.querySelector<HTMLInputElement>(`input[type="radio"][value="${value}"]`)
		?.closest<HTMLLabelElement>('label')
		?.click();
};

const toggleFilter = (label: string) => {
	Array.from(document.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'))
		.find((input) => input.closest('label')?.textContent?.trim() === label)
		?.closest<HTMLLabelElement>('label')
		?.click();
};

test('assignment view splits shared-filename assignments and pins activation', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();

	await page.getByText('Kierros 1').click();
	await expect.element(page.getByText('pack')).toBeInTheDocument();
	await page.getByText('pack').click();
	await vi.waitFor(() => expect(functionsRows().elements()).toHaveLength(1));

	await page.getByRole('button', { name: 'Tree display options' }).click();
	selectSegment('View', 'assignment');
	await userEvent.keyboard('{Escape}');

	await expect.element(page.getByText('Tehtävä A')).toBeInTheDocument();
	await expect.element(page.getByText('Tehtävä B')).toBeInTheDocument();
	await page.getByText('Tehtävä A').click();
	await page.getByText('Tehtävä B').click();
	await vi.waitFor(() => expect(functionsRows().elements()).toHaveLength(2));

	await functionsRows().nth(1).click();
	await vi.waitFor(() =>
		expect(mocks.getSubmissionFiles).toHaveBeenCalledWith(
			expect.objectContaining({ exerciseId: 99, submissionId: 5002 })
		)
	);

	await functionsRows().nth(0).click();
	await vi.waitFor(() =>
		expect(mocks.getSubmissionFiles).toHaveBeenCalledWith(
			expect.objectContaining({ exerciseId: 96, submissionId: 5001 })
		)
	);
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(2));

	expect(JSON.parse(localStorage.getItem(SETTINGS_KEY)!)).toMatchObject({ view: 'assignment' });
});

test('sort by latest reorders weeks, hide-no-submissions prunes, reset restores', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();
	expect(weekRowOrder()).toEqual(['Kierros 1', 'Kierros 2', 'Kierros 3']);

	await page.getByRole('button', { name: 'Tree display options' }).click();
	selectSegment('Sort', 'latest');
	await vi.waitFor(() => expect(weekRowOrder()).toEqual(['Kierros 2', 'Kierros 1', 'Kierros 3']));

	toggleFilter('Hide items without submissions');
	await vi.waitFor(() => expect(weekRowOrder()).toEqual(['Kierros 2', 'Kierros 1']));

	await expect
		.element(
			page
				.getByRole('button', { name: 'Tree display options' })
				.getByText('Custom tree settings active')
		)
		.toBeInTheDocument();

	await page.getByRole('button', { name: 'Reset' }).click();
	await vi.waitFor(() => expect(weekRowOrder()).toEqual(['Kierros 1', 'Kierros 2', 'Kierros 3']));
	expect(document.querySelector('.sr-only')?.textContent).not.toBe('Custom tree settings active');
	expect(JSON.parse(localStorage.getItem(SETTINGS_KEY)!)).toMatchObject({
		sort: 'course',
		hideNoSubmissions: false
	});
});

test('the view radiogroup is arrow-navigable and Escape returns focus to the trigger', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();

	const trigger = page.getByRole('button', { name: 'Tree display options' });
	await trigger.click();

	// Zag moves selection with focus. Scope the query because the pane toggle
	// uses the same role.
	const viewGroup = () => segmentedGroup('View');
	const checkedView = () =>
		viewGroup()?.querySelector<HTMLInputElement>('input[type="radio"]:checked');
	await expect.element(page.getByRole('radio', { name: 'Module' })).toBeInTheDocument();
	checkedView()?.focus();
	await userEvent.keyboard('{ArrowRight}');
	await vi.waitFor(() => {
		expect(checkedView()?.value).toBe('assignment');
		expect(document.activeElement).toBe(checkedView());
	});
	expect(JSON.parse(localStorage.getItem(SETTINGS_KEY)!)).toMatchObject({ view: 'assignment' });

	await userEvent.keyboard('{ArrowLeft}');
	await vi.waitFor(() => {
		expect(checkedView()?.value).toBe('module');
	});

	await userEvent.keyboard('{Escape}');
	await vi.waitFor(() => {
		expect(viewGroup()?.closest('[data-part="content"]')?.getAttribute('data-state')).toBe(
			'closed'
		);
		expect(document.activeElement).toBe(trigger.element());
	});
});

test('keeps tree settings usable in a short dynamic viewport', async () => {
	await page.viewport(1280, 360);
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();

	await page.getByRole('button', { name: 'Tree display options' }).click();
	const content = await vi.waitFor(() => {
		const element = document.querySelector<HTMLElement>(
			'[data-scope="popover"][data-part="content"][data-state="open"]'
		);
		expect(element).not.toBeNull();
		return element!;
	});
	const rect = content.getBoundingClientRect();
	expect(rect.top).toBeGreaterThanOrEqual(0);
	expect(rect.bottom).toBeLessThanOrEqual(window.innerHeight);
	expect(rect.left).toBeGreaterThanOrEqual(0);
	expect(rect.right).toBeLessThanOrEqual(window.innerWidth);
	expect(getComputedStyle(content).maxHeight).not.toBe('none');

	const collapseAll = page.getByRole('button', { name: 'Collapse all' }).element();
	collapseAll.scrollIntoView({ block: 'nearest' });
	await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
	const actionRect = collapseAll.getBoundingClientRect();
	const scrollerRect = content.getBoundingClientRect();
	expect(actionRect.top).toBeGreaterThanOrEqual(scrollerRect.top);
	expect(actionRect.bottom).toBeLessThanOrEqual(scrollerRect.bottom);
});

test('Backspace removes the document block for a focused open file row', async () => {
	await openQuestFile();

	const rowContent = document.querySelector<HTMLElement>('[data-tree-node="2/solo/quest.py"]');
	const row = rowContent?.closest<HTMLElement>('[role="treeitem"]');
	expect(row).not.toBeNull();
	row!.focus();
	await userEvent.keyboard('{Backspace}');
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(0));
});

test('the settings menu closes every comment-free file', async () => {
	await openQuestFile();

	await page.getByRole('button', { name: 'Tree display options' }).click();
	await page.getByRole('button', { name: 'Close files with no comments' }).click();
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(0));
});

test('an open submission keeps its close control in the trailing column', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData() } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();

	await page.getByText('Kierros 1').click();
	await page.getByText('pack').click();
	await page.getByText('functions.py', { exact: true }).click();
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(1));
	await page.getByRole('button', { name: '2 versions', exact: true }).click();
	// The submission rows sit under their assignment group, which opening versions does not expand.
	document.querySelector<HTMLElement>('[data-tree-node="1/pack/functions.py//Task B"]')!.click();

	const versionContent = await vi.waitFor(() => {
		const node = document.querySelector<HTMLElement>(
			'[data-tree-node="1/pack/functions.py@99:5002"]'
		);
		expect(node?.offsetHeight).toBeGreaterThan(0);
		return node;
	});
	const versionRow = versionContent?.closest<HTMLElement>('[role="treeitem"]');
	const rowLayout = versionContent?.parentElement?.parentElement;
	const trailingColumn = rowLayout?.lastElementChild;
	const closeButton = trailingColumn?.querySelector<HTMLElement>(
		'button[aria-label="In document. Select to remove"]'
	);
	expect(versionRow).not.toBeNull();
	expect(closeButton).not.toBeNull();
	expect(versionRow?.getAttribute('aria-keyshortcuts')).toBe('Backspace');

	versionRow!.focus();
	await userEvent.keyboard('{Backspace}');
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(0));
});

test('persisted settings seed a fresh page load', async () => {
	localStorage.setItem(SETTINGS_KEY, JSON.stringify({ view: 'assignment', sort: 'latest' }));
	await render(ReviewPageStateHarness, { props: { data: pageData() } });

	await page.getByText('Kierros 1').click();
	await expect.element(page.getByText('Tehtävä A')).toBeInTheDocument();
	await vi.waitFor(() => expect(weekRowOrder()).toEqual(['Kierros 2', 'Kierros 1', 'Kierros 3']));
	await expect
		.element(
			page
				.getByRole('button', { name: 'Tree display options' })
				.getByText('Custom tree settings active')
		)
		.toBeInTheDocument();
});
