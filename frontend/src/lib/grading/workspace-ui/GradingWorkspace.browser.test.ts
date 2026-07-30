import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { ComponentProps } from 'svelte';
import { newAnnotation } from '$lib/annotations/annotations';
import { loadedFilesFor, week } from '$lib/review/test-fixtures';
import { GRADING_FILE_FILTERS_KEY } from './file-filters';
import GradingWorkspace from './GradingWorkspace.svelte';
import GradingWorkspaceSsrHarness from './GradingWorkspaceSsrHarness.svelte';

const mocks = vi.hoisted(() => {
	const command = () => Object.assign(vi.fn(), { pending: 0 });
	return {
		getSubmissionFiles: vi.fn(),
		loadGradingQueue: vi.fn(),
		loadStudent: vi.fn(),
		saveAssessment: command(),
		previewAssessment: command(),
		sendAssessment: command(),
		sendReadyPage: command()
	};
});

vi.mock(import('$lib/review/review.remote'), () => ({
	getSubmissionFiles: mocks.getSubmissionFiles
}));
vi.mock(import('$lib/grading/grading.remote'), () => ({
	loadGradingQueue: mocks.loadGradingQueue,
	loadStudent: mocks.loadStudent,
	saveAssessment: mocks.saveAssessment,
	previewAssessment: mocks.previewAssessment,
	sendAssessment: mocks.sendAssessment,
	sendReadyPage: mocks.sendReadyPage
}));

beforeEach(async () => {
	await page.viewport(1280, 800);
	vi.clearAllMocks();
	localStorage.clear();
	mocks.getSubmissionFiles.mockResolvedValue([]);
	mocks.previewAssessment.mockResolvedValue({
		html: '<p>preview</p>',
		points: 0
	});
});

const workspaceProps = (): ComponentProps<typeof GradingWorkspace> => {
	const input = {
		courseId: 1,
		weekId: 1,
		module: 'exercise2',
		exerciseId: 102,
		submissionId: 6001
	};
	const initialFiles = loadedFilesFor(input).map((file) => ({
		...file,
		matchesTemplate: file.filename === 'util.py'
	}));
	return {
		courseId: 1,
		exerciseId: 102,
		lang: 'en',
		rubricLang: 'en' as const,
		rubricLanguages: ['en' as const],
		rubric: { title: 'Util rubric', type: 'points', aggregation: 'sum', categories: [] },
		scope: {
			weekId: 1,
			module: 'exercise2',
			submittableFileNames: ['util.py', 'extra.py']
		},
		weeks: [week()],
		entry: {
			studentId: 42,
			submissionId: 6001,
			submissionTime: '2025-07-20T08:00:00Z',
			autoGrade: 4,
			submissionTags: [],
			languageTags: ['en'],
			claimedTagSlugs: [],
			assessmentStatus: null,
			assessmentPoints: null,
			graderUserId: null,
			members: [{ id: 42, fullName: 'Test Student' }],
			assigneeUserId: null,
			gradingMode: 'AUTOMATIC' as const
		},
		initialStudent: {
			studentId: 42,
			submissionId: 6001,
			status: 'ready' as const,
			data: {
				assessment: null,
				submission: {
					grade: 4,
					maxPoints: 10,
					status: 'ready',
					htmlUrl: 'https://aplus.example/submissions/6001',
					fileCount: 2,
					autoFeedback: '',
					submitters: [42],
					submissionTags: []
				},
				lockedByOtherGrader: false
			},
			initialFiles
		},
		entryIndex: 0,
		isTeacher: true,
		initialStepRaw: null,
		layout: { columnLeftPercent: 20, filesPercent: 35, asideWidth: 400 },
		onEntryUpdate: vi.fn()
	};
};

const toggleTemplateFilter = () => {
	Array.from(document.querySelectorAll<HTMLInputElement>('input[type="checkbox"]'))
		.find((input) =>
			input.closest('label')?.textContent?.includes('Hide files matching the template')
		)
		?.closest<HTMLLabelElement>('label')
		?.click();
};

const expandCodeFile = (file: ReturnType<typeof loadedFilesFor>[number], lineCount = 381) => {
	if (file.kind !== 'code') throw new Error('Expected a code file');
	file.code = {
		paletteId: 'test',
		palette: [],
		lines: Array.from({ length: lineCount }, (_, index) => ({
			line: index + 1,
			isTemplate: false,
			tokens: [{ text: `line ${index + 1}`, style: 0 }]
		}))
	};
};

test('hiding template files filters the tree and active document and shows the hidden count', async () => {
	await render(GradingWorkspaceSsrHarness, { props: workspaceProps() });

	await expect.element(page.getByText('code of util.py@6001')).toBeInTheDocument();
	await expect.element(page.getByText('code of extra.py@6001')).toBeInTheDocument();
	expect(page.getByRole('treeitem', { name: 'util.py' }).elements()).toHaveLength(1);

	toggleTemplateFilter();

	await vi.waitFor(() => expect(page.getByText('code of util.py@6001').elements()).toHaveLength(0));
	await expect.element(page.getByText('code of extra.py@6001')).toBeInTheDocument();
	expect(page.getByRole('treeitem', { name: 'util.py' }).elements()).toHaveLength(0);
	expect(page.getByRole('treeitem', { name: 'extra.py' }).elements()).toHaveLength(1);
	await expect.element(page.getByText('1 hidden file')).toBeInTheDocument();

	expect(JSON.parse(localStorage.getItem(GRADING_FILE_FILTERS_KEY)!)).toMatchObject({
		hideTemplateFiles: true
	});

	toggleTemplateFilter();
	await vi.waitFor(() => expect(page.getByText('code of util.py@6001').elements()).toHaveLength(1));
	expect(page.getByText('1 hidden file').elements()).toHaveLength(0);
});

test('keeps every file in one continuous document and reveals a selected editor', async () => {
	await render(GradingWorkspaceSsrHarness, { props: workspaceProps() });

	await expect.element(page.getByText('code of util.py@6001')).toBeInTheDocument();
	await expect.element(page.getByRole('heading', { name: 'extra.py' })).toBeInTheDocument();

	await userEvent.click(page.getByRole('treeitem', { name: 'extra.py' }));

	await expect.element(page.getByText('code of util.py@6001')).toBeInTheDocument();
	await expect.element(page.getByText('code of extra.py@6001')).toBeInTheDocument();
	expect(document.querySelectorAll('.codeblock-root')).toHaveLength(2);
});

test('keeps the file list available between the medium and wide breakpoints', async () => {
	await page.viewport(928, 764);
	await render(GradingWorkspaceSsrHarness, { props: workspaceProps() });

	const filesPanel = document.querySelector<HTMLElement>('#left-pane');
	expect(filesPanel).not.toBeNull();
	await vi.waitFor(() => expect(getComputedStyle(filesPanel!).display).not.toBe('none'));
	await expect.element(page.getByRole('treeitem', { name: 'util.py' })).toBeVisible();

	const filesToggle = page.getByRole('button', { name: 'Files', exact: true });
	await expect.element(filesToggle).toHaveAttribute('aria-pressed', 'true');
	await userEvent.click(filesToggle);
	await vi.waitFor(() => expect(document.querySelector<HTMLElement>('#left-pane')).toBeNull());
	await userEvent.click(filesToggle);
	await expect.element(page.getByRole('treeitem', { name: 'util.py' })).toBeVisible();
});

test('shows a selected file when the initial response contains only another file', async () => {
	const props = workspaceProps();
	const files = props.initialStudent?.status === 'ready' ? props.initialStudent.initialFiles : [];
	if (props.initialStudent?.status !== 'ready') throw new Error('Expected a ready student');
	props.initialStudent = {
		...props.initialStudent,
		initialFiles: files.slice(0, 1)
	};
	expandCodeFile(props.initialStudent.initialFiles[0]);
	mocks.getSubmissionFiles.mockResolvedValue(files.slice(1));

	await render(GradingWorkspaceSsrHarness, { props });

	await expect.element(page.getByText('line 381')).toBeInTheDocument();
	await expect.element(page.getByRole('treeitem', { name: 'extra.py' })).toBeInTheDocument();

	await userEvent.click(page.getByRole('treeitem', { name: 'extra.py' }));

	await expect.element(page.getByText('code of extra.py@6001')).toBeInTheDocument();
	expect(mocks.getSubmissionFiles).toHaveBeenCalledExactlyOnceWith({
		courseId: 1,
		weekId: 1,
		module: 'exercise2',
		exerciseId: 102,
		submissionId: 6001,
		filenames: ['extra.py']
	});
});

test('loads a deferred file when it scrolls into the continuous document viewport', async () => {
	const props = workspaceProps();
	const files = props.initialStudent?.status === 'ready' ? props.initialStudent.initialFiles : [];
	if (props.initialStudent?.status !== 'ready') throw new Error('Expected a ready student');
	props.initialStudent = {
		...props.initialStudent,
		initialFiles: files.slice(0, 1)
	};
	expandCodeFile(props.initialStudent.initialFiles[0]);
	mocks.getSubmissionFiles.mockResolvedValue(files.slice(1));

	await render(GradingWorkspaceSsrHarness, { props });

	await expect.element(page.getByText('line 381')).toBeInTheDocument();
	page.getByRole('heading', { name: 'extra.py' }).element().scrollIntoView({ block: 'center' });

	await expect.element(page.getByText('code of extra.py@6001')).toBeInTheDocument();
	expect(mocks.getSubmissionFiles).toHaveBeenCalledExactlyOnceWith({
		courseId: 1,
		weekId: 1,
		module: 'exercise2',
		exerciseId: 102,
		submissionId: 6001,
		filenames: ['extra.py']
	});
});

test('renders a complete realistically sized grading file without paging', async () => {
	const props = workspaceProps();
	if (props.initialStudent?.status !== 'ready') throw new Error('Expected a ready student');
	const file = props.initialStudent.initialFiles[0];
	if (file.kind !== 'code') throw new Error('Expected a code file');
	file.code = {
		paletteId: 'test',
		palette: [],
		lines: Array.from({ length: 381 }, (_, index) => ({
			line: index + 1,
			isTemplate: index < 297,
			tokens: [{ text: `line ${index + 1}`, style: 0 }]
		}))
	};
	props.initialStudent.initialFiles = [file];
	props.rubric = {
		title: 'Realistic rubric',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: 'Category0001',
				title: { en: 'Correctness' },
				maxPoints: 40,
				phrases: [{ id: 'Phrase0001', points: 5, text: { en: 'Correct behavior' } }]
			},
			{
				id: 'Category0002',
				title: { en: 'Design' },
				maxPoints: 30,
				phrases: [{ id: 'Phrase0002', points: 5, text: { en: 'Clear structure' } }]
			},
			{
				id: 'Category0003',
				title: { en: 'Quality' },
				maxPoints: 30,
				phrases: []
			}
		]
	};
	const annotation = newAnnotation(
		{ startLine: 48, startColumn: 1, endLine: 48, endColumn: 12 },
		{
			contentHtml: '<p>Retry state is reset too early.</p>',
			categoryId: 'Category0001'
		}
	);
	props.initialStudent.data.assessment = {
		exerciseId: 102,
		studentId: 42,
		status: 'SENT',
		graderUserId: 1,
		sentAtMillis: 1,
		sentByUserId: 1,
		revision: '00000000-0000-4000-8000-000000000001',
		assessment: {
			rubricRevision: null,
			rubricStructureHash: null,
			rubricSnapshot: {
				title: props.rubric.title,
				type: 'points',
				aggregation: 'sum',
				outputMaxPoints: null,
				columns: [],
				categories: props.rubric.categories.map((category) => ({
					...category,
					levels: []
				}))
			},
			submissionId: 6001,
			memberIds: [42],
			feedbackLanguage: 'en',
			selections: Object.fromEntries(
				props.rubric.categories.map((category) => [
					category.id,
					{
						items: [],
						pointsOverride: null,
						comment: '',
						grade: null,
						ratingId: null,
						rating: null,
						reviewed: true
					}
				])
			),
			fileAnnotations: { [file.key]: [annotation] },
			sourceExcerpts: {
				[annotation.id]: {
					firstLine: annotation.region.startLine,
					text: 'return retry',
					sourceLanguage: 'python'
				}
			},
			generalFeedback: '',
			staffNotes: '',
			finalGrade: 100
		}
	};

	await render(GradingWorkspaceSsrHarness, { props });

	await expect.element(page.getByText('line 381', { exact: true })).toBeInTheDocument();
	expect(document.querySelectorAll('.codeblock-root')).toHaveLength(1);
	expect(page.getByRole('button', { name: 'Next lines' }).elements()).toHaveLength(0);
});

test('commits a focused numeric grade before the save shortcut snapshots the assessment', async () => {
	const props = workspaceProps();
	props.rubric = {
		title: 'Scored rubric',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: 'Category0001',
				title: { en: 'Quality' },
				maxPoints: 10,
				phrases: []
			}
		]
	};
	props.initialStepRaw = '1';
	await render(GradingWorkspaceSsrHarness, { props });
	const grade = page.getByRole('spinbutton', { name: 'Final grade' });

	await grade.fill('7');
	await userEvent.keyboard('{Control>}s{/Control}');

	await vi.waitFor(() => expect(mocks.saveAssessment).toHaveBeenCalledOnce());
	expect(mocks.saveAssessment.mock.calls[0][0]).toMatchObject({
		assessment: { finalGrade: 7 }
	});
});
