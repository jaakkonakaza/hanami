import { beforeEach, expect, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import { tick } from 'svelte';
import ReviewPageHarness from './ReviewPageHarness.svelte';
import ReviewPageStateHarness from './ReviewPageStateHarness.svelte';
import {
	ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
	EMPTY_USER_PREFERENCES
} from '$lib/settings/preferences';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import type { Week } from '$lib/course/model/progress';
import {
	contentMarkdown,
	regionOf,
	startLine,
	type Annotation
} from '$lib/annotations/annotations';
import { staticCodeForRegion } from '$lib/static-code/build';
import type { StaticCodeBlock } from '$lib/static-code/model';
import { highlightedCodeLines, reviewCourse, reviewPageData } from './test-fixtures';
const mocks = vi.hoisted(() => {
	const command = () => Object.assign(vi.fn(), { pending: 0 });
	return {
		getSubmissionFiles: vi.fn(),
		saveStudentDocument: command(),
		previewFeedbackEmail: command(),
		sendFeedbackEmail: command(),
		saveFilterPreferences: vi.fn()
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
vi.mock(import('$lib/settings/save-preferences'), () => ({
	saveFilterPreferences: mocks.saveFilterPreferences
}));

const SOURCE = ['def greet(name):', '    message = "Hello " + name', '    return message'];

const week: Week = {
	name: { en: 'Week 1', fi: 'Kierros 1' },
	rawName: 'Week 1',
	id: 1,
	points: 0,
	maxPoints: 10,
	modules: ['exercise1'],
	assignments: [
		{
			id: 101,
			name: { en: 'Exercise 1', fi: 'Tehtävä 1' },
			moduleName: 'exercise1',
			submittableFileNames: ['hello.py'],
			points: 8,
			maxPoints: 10,
			submissionCount: 1,
			submissionsWithPoints: [{ id: 5001, submissionTime: '2025-07-21T17:14:03Z', grade: 8 }],
			bestSubmissionId: 5001
		}
	],
	moduleFiles: {
		exercise1: [{ filename: 'hello.py', exerciseId: 101, submissionId: 5001 }]
	}
};

const fileRef = {
	weekId: 1,
	module: 'exercise1',
	filename: 'hello.py',
	exerciseId: 101,
	submissionId: 5001
};

const pageData = (commentRail = false) =>
	reviewPageData({
		course: reviewCourse(7),
		lang: 'en',
		weeksRegion: streamedRegionOf([week]),
		studentWeeksRegion: streamedRegionOf([week]),
		studentId: '42',
		studentNameRegion: streamedRegionOf<string | null>('Test Student'),
		columnLeftPercent: 20,
		preferences: {
			...EMPTY_USER_PREFERENCES,
			filters: commentRail ? { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } } : {}
		},
		documentData: {
			document: {
				studentId: '42',
				title: 'Week 1 feedback',
				sharedWithStudent: false,
				blocks: [],
				fileAnnotations: {}
			},
			documentId: '1',
			updatedAtMillis: 100
		},
		documentsRegion: streamedRegionOf({
			items: [
				{
					id: '1',
					studentId: 42,
					student: null,
					title: 'Week 1 feedback',
					commentCount: 0,
					sharedWithStudent: false,
					updatedAtMillis: 1
				}
			],
			nextCursor: null
		})
	});

const renderReviewPage = (data: ReturnType<typeof pageData>, markdownMode = false) =>
	render(ReviewPageHarness, { props: { data, markdownMode } });

const renderReviewPageState = (data: ReturnType<typeof pageData>, markdownMode = false) =>
	render(ReviewPageStateHarness, { props: { data, markdownMode } });

beforeEach(async () => {
	await page.viewport(1280, 800);
	localStorage.clear();
	vi.clearAllMocks();
	mocks.getSubmissionFiles.mockResolvedValue([
		{
			key: '1/exercise1/hello.py@101:5001',
			ref: fileRef,
			filename: 'hello.py',
			submissionTime: '2025-07-21T17:14:03Z',
			grade: 8,
			maxPoints: 10,
			submissionHtmlUrl: 'https://aplus.example/ex1',
			submissionTags: [],
			code: highlightedCodeLines(SOURCE),
			unchangedLines: []
		}
	]);
	mocks.saveStudentDocument.mockResolvedValue({
		success: true,
		documentId: 1,
		updatedAtMillis: 101
	});
	mocks.previewFeedbackEmail.mockResolvedValue({
		status: 'ready',
		subject: 'Week 1 feedback',
		html: '<p>preview</p>'
	});
	mocks.sendFeedbackEmail.mockResolvedValue({
		status: 'sent',
		recipients: ['student@example.com', 'staff@example.com'],
		updatedAtMillis: 102
	});
	mocks.saveFilterPreferences.mockResolvedValue(undefined);
});

const codePre = () => document.querySelector<HTMLElement>('pre.code-block');

const commentEditors = () =>
	Array.from(document.querySelectorAll<HTMLElement>('[id^="annotation-editor-"]'));

async function expectCommentEditorFocused(count: number) {
	await vi.waitFor(
		() => {
			expect(commentEditors()).toHaveLength(count);
			const focused = document.activeElement?.closest('[id^="annotation-editor-"]');
			expect(focused).toBe(commentEditors()[count - 1]);
		},
		{ timeout: 5_000 }
	);
}

/** Press (Shift+)Tab until the predicate matches the focused element. */
async function tabUntil(predicate: (el: Element | null) => boolean, { shift = false } = {}) {
	const path: string[] = [];
	for (let i = 0; i < 80; i++) {
		if (predicate(document.activeElement)) return;
		path.push(
			`${document.activeElement?.tagName}#${document.activeElement?.id}.${document.activeElement?.className}`.slice(
				0,
				80
			)
		);
		await userEvent.keyboard(shift ? '{Shift>}{Tab}{/Shift}' : '{Tab}');
	}
	throw new Error(`tabUntil: no focused element matched; focus path:\n${path.join('\n')}`);
}

async function expectCodeVisible() {
	await expect.element(page.getByText('def greet(name):')).toBeInTheDocument();
}

function openTreeContextMenu(nodeId: string) {
	document
		.querySelector<HTMLElement>(`[data-tree-node="${nodeId}"]`)
		?.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, clientX: 40, clientY: 40 }));
}

async function clickMenuAction(label: string) {
	await tick();
	const action = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
		(button) => button.textContent?.trim() === label
	);
	expect(action).toBeDefined();
	await userEvent.click(action!);
}

const codeText = (code: StaticCodeBlock) =>
	code.lines.map((line) => line.tokens.map((token) => token.text).join('')).join('\n');

const highlightedText = (code: StaticCodeBlock) =>
	code.lines
		.flatMap((line) => line.tokens)
		.filter((token) => token.highlighted)
		.map((token) => token.text)
		.join('');

function expectEmailRequest(mock: ReturnType<typeof vi.fn>, expectedUpdatedAtMillis: number) {
	expect(mock).toHaveBeenCalledWith({ courseId: 7, documentId: '1', expectedUpdatedAtMillis });
}

/**
 * The email is rendered from the saved document, so the annotations the last save persisted are
 * what the student receives. Their regions are resolved against the same source the code panel
 * showed, which is how a selection reaches the email.
 */
function expectSavedAnnotations(
	comments: { line: number; comment: string }[],
	{ fullLine = false } = {}
) {
	const { document } = mocks.saveStudentDocument.mock.calls.at(-1)![0];
	const annotations = document.fileAnnotations['1/exercise1/hello.py@101:5001'] as Annotation[];
	expect(annotations).toHaveLength(comments.length);
	annotations.forEach((annotation, i) => {
		const { line, comment } = comments[i];
		expect(startLine(annotation)).toBe(line);
		expect(contentMarkdown(annotation)).toContain(comment);
		const code = staticCodeForRegion(highlightedCodeLines(SOURCE), regionOf(annotation));
		const source = SOURCE[line - 1];
		expect(codeText(code)).toContain(source);
		if (fullLine) {
			expect(highlightedText(code)).toBe(source);
		} else {
			expect(highlightedText(code)).not.toBe('');
			expect(source).toContain(highlightedText(code));
		}
	});
}

const openEmailDialog = async () => {
	await renderReviewPage(pageData());
	await page.getByRole('button', { name: 'Email feedback' }).click();
};

const sendEmailFromNavbar = async () => {
	await openEmailDialog();
	await expect.element(page.getByRole('button', { name: 'Send email' })).toBeEnabled();
	await page.getByRole('button', { name: 'Send email' }).click();
};

export {
	clickMenuAction,
	codePre,
	commentEditors,
	expectCodeVisible,
	expectCommentEditorFocused,
	expectEmailRequest,
	expectSavedAnnotations,
	mocks,
	openEmailDialog,
	openTreeContextMenu,
	pageData,
	renderReviewPage,
	renderReviewPageState,
	sendEmailFromNavbar,
	tabUntil
};
