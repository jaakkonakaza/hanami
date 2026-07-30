import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import ReviewPageStateHarness from './ReviewPageStateHarness.svelte';
import { newAnnotation } from '$lib/annotations/annotations';
import type { Annotation } from '$lib/annotations/annotations';
import type { Week } from '$lib/course/model/progress';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import type { Block, CommentBlock, FileBlock } from '$lib/documents/schema';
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
				submissionCount: 2,
				submissionsWithPoints: [
					{ id: 5001, submissionTime: '2025-07-21T08:30:00Z', grade: 5 },
					{ id: 5002, submissionTime: '2025-07-22T10:00:00Z', grade: 7 }
				],
				bestSubmissionId: 5002
			}
		],
		moduleFiles: {
			pack: [{ filename: 'functions.py', exerciseId: 99, submissionId: 5002 }]
		}
	}
];

const fileBlock: FileBlock = {
	type: 'file',
	id: 'blk-file',
	ref: { weekId: 1, module: 'pack', filename: 'functions.py', exerciseId: 99, submissionId: 5002 }
};
const commentBlock: CommentBlock = {
	type: 'comment',
	id: 'blk-comment',
	content: '<p>Intro comment</p>'
};

const pageData = (blocks: Block[], fileAnnotations: Record<string, Annotation[]> = {}) =>
	reviewPageData({
		course: reviewCourse(78),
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
				blocks,
				fileAnnotations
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
	mocks.getSubmissionFiles.mockImplementation(async (input) => {
		const submissionId = input.submissionId as number;
		const ref = { ...fileBlock.ref, submissionId };
		return [
			{
				key: `1/pack/functions.py@99:${submissionId}`,
				ref,
				filename: 'functions.py',
				submissionTime: submissionId === 5002 ? '2025-07-22T10:00:00Z' : '2025-07-21T08:30:00Z',
				grade: submissionId === 5002 ? 7 : 5,
				maxPoints: 10,
				submissionHtmlUrl: 'https://aplus.example/ex',
				submissionTags: [],
				aplusFeedback: '<p>Automated feedback</p>',
				code: highlightedCodeLines(['# functions.py of exercise 99']),
				unchangedLines: []
			}
		];
	});
	mocks.saveStudentDocument.mockResolvedValue({ success: true, documentId: 1 });
});

const outlineIds = () =>
	Array.from(document.querySelectorAll('[data-outline-id]')).map((el) =>
		el.getAttribute('data-outline-id')
	);

const documentBlockIds = () =>
	Array.from(document.querySelectorAll('[data-block-id]')).map((el) =>
		el.getAttribute('data-block-id')
	);

const nativeDragEvent = (
	type: string,
	dataTransfer: DataTransfer,
	clientX: number,
	clientY: number
) => new DragEvent(type, { bubbles: true, cancelable: true, clientX, clientY, dataTransfer });

const showDocumentOutline = () => {
	const button = document.querySelector<HTMLButtonElement>('[data-library-view="outline"]');
	expect(button).not.toBeNull();
	button!.click();
};

const renderDocumentOutline = async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock, commentBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();
	await showDocumentOutline();
	await vi.waitFor(() => expect(outlineIds()).toEqual(['blk-file', 'blk-comment']));
};

test('toggle shows the outline in document order and a row click scrolls to the block', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock, commentBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();
	await expect.element(page.getByRole('textbox', { name: 'Title' })).toHaveValue('Feedback');

	await showDocumentOutline();
	await vi.waitFor(() => expect(outlineIds()).toEqual(['blk-file', 'blk-comment']));
	expect(document.querySelector('[data-outline-id="blk-comment"]')?.textContent).toContain(
		'Intro comment'
	);
	expect(document.querySelector('[data-outline-id="blk-file"] button')).toBeNull();
	expect(document.querySelector('a[href="https://aplus.example/ex"] button')).toBeNull();
	expect(JSON.parse(localStorage.getItem('hanami:tree-settings')!)).toMatchObject({
		pane: 'outline'
	});

	document.querySelector<HTMLElement>('[data-outline-id="blk-file"]')!.click();
	await vi.waitFor(() => {
		expect(
			document.querySelector('[data-file-card-header-body].border-primary-400-600')
		).not.toBeNull();
	});
});

test('the document title row focuses the title editor', async () => {
	await renderDocumentOutline();

	await page.getByRole('button', { name: 'Edit document title' }).click();
	expect(document.activeElement).toBe(page.getByRole('textbox', { name: 'Title' }).element());
});

test('a single hidden open file control closes that file', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();

	const openCount = page.getByRole('button', { name: '1 open' });
	await expect.element(openCount).toHaveAttribute('title', 'Close file');
	await openCount.click();
	await expect.element(page.getByText('# functions.py of exercise 99')).not.toBeInTheDocument();
});

test('file rows include every annotation and dragging a comment targets its whole file block', async () => {
	const key = '1/pack/functions.py@99:5002';
	const improve = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 5 },
		{ id: 'Improve00001', contentHtml: '<p>Handle the empty case.</p>', tone: 'improve' }
	);
	const staff = newAnnotation(
		{ startLine: 1, startColumn: 6, endLine: 1, endColumn: 10 },
		{ id: 'StaffNote001', contentHtml: '<p>Discuss this after grading.</p>', staffOnly: true }
	);
	await render(ReviewPageStateHarness, {
		props: { data: pageData([fileBlock, commentBlock], { [key]: [staff, improve] }) }
	});
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();
	await showDocumentOutline();

	const improveRow = page.getByRole('button', { name: /Handle the empty case/ }).element();
	const staffRow = page.getByRole('button', { name: /Discuss this after grading/ }).element();
	expect(improveRow.closest('[data-outline-row]')?.getAttribute('data-outline-row')).toBe(
		'blk-file'
	);
	expect(staffRow.querySelector('svg')).not.toBeNull();
	expect(improveRow.className).toContain('bg-error');
	expect(improveRow.compareDocumentPosition(staffRow) & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(
		0
	);

	await userEvent.click(improveRow);
	await vi.waitFor(() => {
		expect(document.activeElement?.closest('[data-annotation-id="Improve00001"]')).not.toBeNull();
	});

	const sourceRect = improveRow.getBoundingClientRect();
	const outlineContainer = improveRow.closest('[data-outline-row]')!.parentElement!.parentElement!;
	const rows = outlineContainer.querySelectorAll<HTMLElement>('[data-outline-row]');
	const dropY = rows[rows.length - 1].getBoundingClientRect().bottom + 2;
	const dataTransfer = new DataTransfer();
	improveRow.dispatchEvent(
		nativeDragEvent('dragstart', dataTransfer, sourceRect.left + 2, sourceRect.top + 2)
	);
	await vi.waitFor(() => {
		expect(improveRow.closest('[data-outline-row]')?.className).toContain('opacity-40');
	});
	outlineContainer.dispatchEvent(
		nativeDragEvent('dragover', dataTransfer, sourceRect.left + 2, dropY)
	);
	await vi.waitFor(() => {
		expect(outlineContainer.querySelector('.h-1.rounded-full.bg-primary-500')).not.toBeNull();
	});
	outlineContainer.dispatchEvent(nativeDragEvent('drop', dataTransfer, sourceRect.left + 2, dropY));
	await vi.waitFor(() => {
		expect(outlineIds()).toEqual(['blk-comment', 'blk-file']);
		expect(documentBlockIds()).toEqual(['blk-comment', 'blk-file']);
	});
});

test('keyboard reorder from the outline stays in sync with the document', async () => {
	await renderDocumentOutline();
	expect(documentBlockIds()).toEqual(['blk-file', 'blk-comment']);

	document.querySelector<HTMLElement>('[data-outline-id="blk-file"]')!.focus();
	await userEvent.keyboard('{Alt>}{ArrowDown}{/Alt}');
	await vi.waitFor(() => {
		expect(outlineIds()).toEqual(['blk-comment', 'blk-file']);
		expect(documentBlockIds()).toEqual(['blk-comment', 'blk-file']);
	});

	await userEvent.keyboard('{Alt>}{ArrowUp}{/Alt}');
	await vi.waitFor(() => {
		expect(outlineIds()).toEqual(['blk-file', 'blk-comment']);
		expect(documentBlockIds()).toEqual(['blk-file', 'blk-comment']);
	});
});

test('plain Arrow/Home/End rove focus between outline rows and Enter activates', async () => {
	await renderDocumentOutline();

	const fileRow = document.querySelector<HTMLElement>('[data-outline-id="blk-file"]')!;
	const commentRow = document.querySelector<HTMLElement>('[data-outline-id="blk-comment"]')!;

	fileRow.focus();
	await userEvent.keyboard('{ArrowDown}');
	await vi.waitFor(() => expect(document.activeElement).toBe(commentRow));
	expect(outlineIds()).toEqual(['blk-file', 'blk-comment']);

	await userEvent.keyboard('{Home}');
	await vi.waitFor(() => expect(document.activeElement).toBe(fileRow));
	expect(fileRow.getAttribute('tabindex')).toBe('0');
	expect(commentRow.getAttribute('tabindex')).toBe('-1');
	await userEvent.keyboard('{End}');
	await vi.waitFor(() => expect(document.activeElement).toBe(commentRow));

	fileRow.focus();
	await userEvent.keyboard('{Enter}');
	await vi.waitFor(() =>
		expect(
			document.querySelector('[data-file-card-header-body].border-primary-400-600')
		).not.toBeNull()
	);
});

test('an empty document shows the outline empty state with a hint back to Files', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([]) } });
	await expect.element(page.getByText('Kierros 1')).toBeInTheDocument();
	await expect.element(page.getByRole('button', { name: 'Add files' })).toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Add comment' }).first()).toBeVisible();
	expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth);
	await showDocumentOutline();
	await vi.waitFor(() => {
		const pane = document.querySelector('#left-pane');
		expect(pane?.textContent).toContain('No files in this document yet');
		expect(pane?.textContent).toContain('Switch to Files to add some.');
	});
});

test('the document title and file cards remain usable without horizontal overflow on mobile', async () => {
	await page.viewport(360, 740);
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();

	const title = page.getByRole('textbox', { name: 'Title' });
	await title.fill('A mobile feedback title that is intentionally long');
	await expect.element(title).toHaveValue('A mobile feedback title that is intentionally long');

	const fileToolbar = document.querySelector<HTMLElement>(
		'[role="toolbar"][aria-label="functions.py"]'
	)!;
	const dragHandle = page.getByRole('button', { name: 'Drag to reorder' }).element();
	expect(dragHandle.classList.contains('hidden')).toBe(false);
	const bounds = fileToolbar.getBoundingClientRect();
	expect(bounds.left).toBeGreaterThanOrEqual(0);
	expect(bounds.right).toBeLessThanOrEqual(window.innerWidth);
	expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth);
});

test('collapsing a file hides only its code and keeps the complete header available', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();

	const drag = page.getByRole('button', { name: 'Drag to reorder' });
	const collapse = page.getByRole('button', { name: 'Collapse file' });
	expect(drag.element().closest('[data-file-header-grid]')).toBe(
		collapse.element().closest('[data-file-header-grid]')
	);
	expect(
		drag.element().closest('[data-file-header-row]')?.getAttribute('data-file-header-row')
	).toBe('primary');
	expect(
		collapse.element().closest('[data-file-header-row]')?.getAttribute('data-file-header-row')
	).toBe('secondary');

	await collapse.click();
	await expect.element(page.getByText('# functions.py of exercise 99')).not.toBeInTheDocument();
	await expect.element(page.getByRole('heading', { name: 'functions.py' })).toBeVisible();
	expect(
		document.querySelector('[role="toolbar"][aria-label="functions.py"]')?.textContent
	).toContain('Task B');
	await expect.element(page.getByRole('button', { name: /Best/ })).toBeVisible();
	expect(document.body.textContent).not.toContain(
		"No comments, so this file won't appear in the email"
	);
});

test('the submission picker uses a replace or add choice and a star for the best submission', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();

	await page.getByRole('button', { name: /Best/ }).click();
	await expect.element(page.getByRole('radio', { name: 'Replace' })).toBeChecked();
	await expect.element(page.getByRole('radio', { name: 'Add copy' })).toBeVisible();
	expect(document.querySelector('[role="listbox"] [title="Best"] svg')).not.toBeNull();

	(page.getByRole('radio', { name: 'Add copy' }).element() as HTMLInputElement).click();
	const oldSubmission = Array.from(document.querySelectorAll<HTMLElement>('[role="option"]')).find(
		(option) => option.textContent?.includes('5/10')
	)!;
	oldSubmission.click();
	await vi.waitFor(() => expect(document.querySelectorAll('[data-block-id]')).toHaveLength(2));
});

test('file actions provide one icon-backed menu and view-only A+ feedback', async () => {
	await render(ReviewPageStateHarness, { props: { data: pageData([fileBlock, commentBlock]) } });
	await expect.element(page.getByText('# functions.py of exercise 99')).toBeInTheDocument();
	expect(page.getByRole('button', { name: 'Close file' }).query()).toBeNull();

	await page.getByRole('button', { name: 'Block actions' }).click();
	const actions = [
		'Move down',
		'Show A+ feedback',
		'Show in file tree',
		'Open assignment in A+',
		'Copy file link',
		'Remove from document'
	];
	for (const action of actions) {
		const item = page.getByRole('menuitem', { name: action }).element();
		expect(item.querySelector('svg')).not.toBeNull();
	}

	await page.getByRole('menuitem', { name: 'Show A+ feedback' }).click();
	await expect
		.element(page.getByRole('dialog', { name: 'A+ feedback for functions.py' }))
		.toBeVisible();
	const feedback = page.getByTitle('Preview A+ feedback for functions.py').element();
	expect(feedback).toBeInstanceOf(HTMLIFrameElement);
	expect(feedback.getAttribute('sandbox')).toBe('allow-popups allow-popups-to-escape-sandbox');
	expect(feedback.getAttribute('srcdoc')).toContain('Automated feedback');
	expect(feedback.getAttribute('srcdoc')).toContain("script-src 'none'");
});
