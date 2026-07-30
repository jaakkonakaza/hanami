import { beforeEach, expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { goto } from '$app/navigation';
import CodeQuestionWorkspaceTestHarness from './CodeQuestionWorkspaceTestHarness.svelte';
import type { Course } from '$lib/course/model/course';
import type { CodeQuestionDetail } from './model';
import {
	selectElementTextWithPointer,
	waitForActiveElementWithin
} from '../../test-utils/browser-interactions';

vi.mock(import('$app/navigation'), () => ({
	beforeNavigate: vi.fn(),
	goto: vi.fn()
}));

const id = 'Ab3dEf6hIj9K';
const course = {
	id: 1,
	slug: 'programming',
	name: 'Programming',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'STUDENT',
	available: true
} satisfies Course;
const detail = {
	summary: {
		id,
		studentUserId: 12,
		studentUsername: 'student',
		studentName: 'Student',
		participantPageUrl: null,
		title: 'Initial question',
		fileCount: 1,
		questionCount: 0,
		contentBytes: 3,
		createdAtMillis: 1,
		updatedAtMillis: 1,
		expiresAtMillis: 7 * 86_400_000 + 1
	},
	files: [{ id, path: 'main.py', byteSize: 3, lineCount: 1 }],
	questions: [],
	editable: true
} satisfies CodeQuestionDetail;

beforeEach(async () => {
	await page.viewport(1280, 800);
});

test('loads the selected file after browser mount and surfaces an autosave revision conflict', async () => {
	const loadFile = vi.fn(async () => ({
		id,
		path: 'main.py',
		lines: {
			paletteId: 'test',
			palette: [],
			lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'pass', style: 0 }] }]
		}
	}));
	const update = vi.fn(async () => ({ status: 'conflict' as const }));
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile,
				update,
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	await expect.element(page.getByText('pass')).toBeInTheDocument();
	expect(loadFile).toHaveBeenCalledWith({
		courseId: 1,
		requestId: id,
		fileId: id
	});
	const title = page.getByRole('textbox', { name: 'Question title' });
	await userEvent.fill(title, 'Changed question');
	await vi.waitFor(() => expect(update).toHaveBeenCalledOnce(), {
		timeout: 2_000
	});
	await expect.element(page.getByText('Changed elsewhere', { exact: true })).toBeInTheDocument();
});

test('loads every remaining file after showing the initial file', async () => {
	const extraId = 'Lm4nOp7qRs0T';
	const detailWithFiles: CodeQuestionDetail = {
		...detail,
		summary: { ...detail.summary, fileCount: 2 },
		files: [...detail.files, { id: extraId, path: 'extra.py', byteSize: 5, lineCount: 1 }]
	};
	const loadFile = vi.fn(async ({ fileId }: { fileId: string }) => ({
		id: fileId,
		path: 'extra.py',
		lines: {
			paletteId: 'test',
			palette: [],
			lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'extra', style: 0 }] }]
		}
	}));

	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail: detailWithFiles,
			initialFile: {
				id,
				path: 'main.py',
				lines: {
					paletteId: 'test',
					palette: [],
					lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'first', style: 0 }] }]
				}
			},
			services: {
				loadFile,
				update: vi.fn(),
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	await expect.element(page.getByText('first', { exact: true })).toBeInTheDocument();
	await expect.element(page.getByText('extra', { exact: true })).toBeInTheDocument();
	expect(loadFile).toHaveBeenCalledOnce();
	expect(loadFile).toHaveBeenCalledWith({
		courseId: 1,
		requestId: id,
		fileId: extraId
	});
});

test('retries a file that failed during background loading', async () => {
	const loadFile = vi
		.fn()
		.mockRejectedValueOnce(new Error('temporary failure'))
		.mockResolvedValue({
			id,
			path: 'main.py',
			lines: {
				paletteId: 'test',
				palette: [],
				lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'recovered', style: 0 }] }]
			}
		});

	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile,
				update: vi.fn(),
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	await expect.element(page.getByText('The file could not be loaded.')).toBeInTheDocument();
	await userEvent.click(page.getByRole('button', { name: 'Try again' }));
	await expect.element(page.getByText('recovered', { exact: true })).toBeInTheDocument();
	expect(loadFile).toHaveBeenCalledTimes(2);
});

test('matches the pending file shape and uses independently scrollable resizable panes', async () => {
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile: () => new Promise(() => undefined),
				update: vi.fn(),
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	const header = document.querySelector('header');
	const aside = document.querySelector('aside');
	const content = document.querySelector<HTMLElement>('[data-code-question-content]');
	expect(header).not.toBeNull();
	expect(aside).not.toBeNull();
	expect(content).not.toBeNull();
	// The header is a flex row above the scrolling panes, not an overlay pinned to chrome.
	expect(getComputedStyle(header!).position).toBe('static');
	expect(getComputedStyle(aside!.closest('[data-scroll-region]') ?? aside!).overflowY).toBe('auto');
	expect(getComputedStyle(content!.closest('[data-scroll-region]') ?? content!).overflowY).toBe(
		'auto'
	);
	const separator = document.querySelector<HTMLElement>('[role="separator"]');
	expect(separator).not.toBeNull();
	expect(separator).toHaveAttribute('aria-controls', 'code-question-files code-question-code');
	expect(separator).toHaveAttribute('aria-valuenow', '22');
	separator?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '24'));
	expect(content?.querySelectorAll('.skeleton-bar').length).toBeGreaterThan(8);
	await expect.element(page.getByText('main.py', { exact: true }).last()).toBeInTheDocument();
});

test('keeps the file list in a mobile drawer', async () => {
	await page.viewport(390, 844);
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile: async () => ({
					id,
					path: 'main.py',
					lines: { paletteId: 'test', palette: [], lines: [] }
				}),
				update: vi.fn(),
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	const filesPanel = document.querySelector<HTMLElement>('#code-question-files');
	expect(filesPanel).not.toBeNull();
	expect(getComputedStyle(filesPanel!).display).toBe('none');
	const content = document.querySelector<HTMLElement>('[data-code-question-content]')!;
	const filesButton = page.getByRole('button', { name: 'Files', exact: true });
	expect(Number.parseFloat(getComputedStyle(content).paddingBottom)).toBeGreaterThanOrEqual(80);
	expect(
		Number.parseFloat(getComputedStyle(filesButton.element().parentElement!).bottom)
	).toBeGreaterThanOrEqual(16);

	await filesButton.click();
	await expect.element(page.getByRole('dialog', { name: 'Files' })).toBeVisible();
	await page.getByRole('button', { name: 'main.py', exact: true }).last().click();
	await expect.element(page.getByRole('dialog', { name: 'Files' })).not.toBeInTheDocument();

	await page.viewport(800, 844);
	await vi.waitFor(() => expect(getComputedStyle(filesPanel!).display).not.toBe('none'));
	expect(Number.parseFloat(getComputedStyle(content).paddingBottom)).toBeLessThan(80);
	expect(filesButton.elements()).toHaveLength(0);
});

test('renders staff rail questions as keyboard-accessible read-only content', async () => {
	await page.viewport(1280, 800);
	const staffCourse = { ...course, role: 'ASSISTANT' as const };
	const readOnlyDetail: CodeQuestionDetail = {
		...detail,
		editable: false,
		questions: [
			{
				id: 'Lm4nOp7qRs0T',
				fileId: id,
				region: { startLine: 1 },
				markdown: 'Why is this immutable?'
			}
		]
	};
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course: staffCourse,
			detail: readOnlyDetail,
			commentRail: true,
			services: {
				loadFile: async () => ({
					id,
					path: 'main.py',
					lines: {
						paletteId: 'test',
						palette: [],
						lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'pass', style: 0 }] }]
					}
				}),
				update: vi.fn(),
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	const question = page.getByRole('button', { name: 'main.py:1' });
	question.element().focus();
	await userEvent.keyboard('{Enter}');
	expect(document.querySelector('[contenteditable="true"]')).toBeNull();
	await expect.element(page.getByText('pass', { exact: true })).toBeInTheDocument();
});

test('lets a student write and autosave a question on selected code', async () => {
	const update = vi.fn(async () => ({
		status: 'saved' as const,
		updatedAtMillis: 2
	}));
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile: async () => ({
					id,
					path: 'main.py',
					lines: {
						paletteId: 'test',
						palette: [],
						lines: [
							{
								line: 1,
								isTemplate: false,
								tokens: [{ text: 'pass', style: 0 }]
							}
						]
					}
				}),
				update,
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	selectElementTextWithPointer(page.getByText('pass', { exact: true }).element());
	await waitForActiveElementWithin('[data-annotation-id]');
	await userEvent.keyboard('Why does this work?');

	await vi.waitFor(
		() =>
			expect(update).toHaveBeenLastCalledWith(
				expect.objectContaining({
					questions: [
						expect.objectContaining({
							fileId: id,
							markdown: 'Why does this work?'
						})
					]
				})
			),
		{ timeout: 5_000 }
	);
	await expect.element(page.getByText('Why does this work?')).toBeInTheDocument();
});

test('keeps a new question focused while it moves into the desktop comment rail', async () => {
	await page.viewport(1280, 800);
	const update = vi.fn(async () => ({
		status: 'saved' as const,
		updatedAtMillis: 2
	}));
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			commentRail: true,
			services: {
				loadFile: async () => ({
					id,
					path: 'main.py',
					lines: {
						paletteId: 'test',
						palette: [],
						lines: [
							{
								line: 1,
								isTemplate: false,
								tokens: [{ text: 'pass', style: 0 }]
							}
						]
					}
				}),
				update,
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	selectElementTextWithPointer(page.getByText('pass', { exact: true }).element());
	await waitForActiveElementWithin('[data-annotation-rail-entry]');
	await userEvent.keyboard('Why does this stay focused?');

	await vi.waitFor(
		() =>
			expect(update).toHaveBeenLastCalledWith(
				expect.objectContaining({
					questions: [
						expect.objectContaining({
							fileId: id,
							markdown: 'Why does this stay focused?'
						})
					]
				})
			),
		{ timeout: 5_000 }
	);
	expect(document.activeElement?.closest('[data-annotation-rail-entry]')).not.toBeNull();
});

test('deletes and leaves the workspace even when the latest save failed', async () => {
	const deleteRequest = vi.fn(async () => ({ status: 'deleted' as const }));
	const update = vi.fn(async () => {
		throw new Error('save failed');
	});
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile: async () => ({
					id,
					path: 'main.py',
					lines: { paletteId: 'test', palette: [], lines: [] }
				}),
				update,
				deleteFile: vi.fn(),
				delete: deleteRequest
			}
		}
	});

	await userEvent.fill(page.getByRole('textbox', { name: 'Question title' }), 'Unsaved title');
	await vi.waitFor(() => expect(update).toHaveBeenCalledOnce(), {
		timeout: 2_000
	});
	const deleteTrigger = page.getByRole('button', {
		name: 'Delete',
		exact: true
	});
	await userEvent.click(deleteTrigger);
	await userEvent.click(page.getByRole('button', { name: 'Delete permanently' }));

	await vi.waitFor(() => expect(deleteRequest).toHaveBeenCalledOnce());
	expect(deleteRequest).toHaveBeenCalledWith({
		courseId: 1,
		requestId: id,
		expectedUpdatedAtMillis: 1
	});
	await expect
		.element(page.getByRole('button', { name: 'Delete permanently' }))
		.not.toBeInTheDocument();
	await vi.waitFor(() => expect(document.activeElement).toBe(deleteTrigger.element()));
	expect(goto).toHaveBeenCalledWith(new URL('/programming/code-questions', location.href).href);
});

test('freezes the workspace when deletion detects a stale course', async () => {
	vi.mocked(goto).mockClear();
	const deleteRequest = vi.fn(async () => ({ status: 'conflict' as const }));
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			initialFile: {
				id,
				path: 'main.py',
				lines: { paletteId: 'test', palette: [], lines: [] }
			},
			services: {
				loadFile: vi.fn(),
				update: vi.fn(async () => ({ status: 'saved' as const, updatedAtMillis: 2 })),
				deleteFile: vi.fn(),
				delete: deleteRequest
			}
		}
	});

	await userEvent.click(page.getByRole('button', { name: 'Delete', exact: true }));
	await userEvent.click(page.getByRole('button', { name: 'Delete permanently' }));

	await vi.waitFor(() => expect(deleteRequest).toHaveBeenCalledOnce());
	expect(deleteRequest).toHaveBeenCalledWith({
		courseId: 1,
		requestId: id,
		expectedUpdatedAtMillis: 1
	});
	await expect.element(page.getByText('Changed elsewhere', { exact: true })).toBeInTheDocument();
	expect(goto).not.toHaveBeenCalled();
});

test('shows title validation inline and saves after the title is corrected', async () => {
	const update = vi.fn(async () => ({
		status: 'saved' as const,
		updatedAtMillis: 2
	}));
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail,
			services: {
				loadFile: async () => ({
					id,
					path: 'main.py',
					lines: { paletteId: 'test', palette: [], lines: [] }
				}),
				update,
				deleteFile: vi.fn(),
				delete: vi.fn()
			}
		}
	});

	const title = page.getByRole('textbox', { name: 'Question title' });
	await userEvent.fill(title, '');
	await expect.element(page.getByText('Enter a question title.')).toBeInTheDocument();
	await new Promise((resolve) => setTimeout(resolve, 900));
	expect(update).not.toHaveBeenCalled();

	await userEvent.fill(title, 'Corrected question');
	await vi.waitFor(() => expect(update).toHaveBeenCalledOnce(), {
		timeout: 2_000
	});
	await expect.element(page.getByTestId('save-status')).toHaveTextContent('saved');
	await expect.element(page.getByText('Enter a question title.')).not.toBeInTheDocument();
});

test('removes an added file and keeps another file selected', async () => {
	const extraId = 'Lm4nOp7qRs0T';
	const detailWithFiles: CodeQuestionDetail = {
		...detail,
		summary: { ...detail.summary, fileCount: 2 },
		files: [...detail.files, { id: extraId, path: 'extra.py', byteSize: 4, lineCount: 1 }]
	};
	const deleteFile = vi.fn(async () => ({
		status: 'saved' as const,
		files: detail.files,
		updatedAtMillis: 2
	}));
	await render(CodeQuestionWorkspaceTestHarness, {
		props: {
			course,
			detail: detailWithFiles,
			services: {
				loadFile: async ({ fileId }) => ({
					id: fileId,
					path: fileId === extraId ? 'extra.py' : 'main.py',
					lines: { paletteId: 'test', palette: [], lines: [] }
				}),
				update: vi.fn(async () => ({
					status: 'saved' as const,
					updatedAtMillis: 3
				})),
				deleteFile,
				delete: vi.fn()
			}
		}
	});

	await page.getByRole('button', { name: 'Remove file: extra.py' }).click();
	await page.getByRole('button', { name: 'Remove file', exact: true }).click();

	await vi.waitFor(() =>
		expect(deleteFile).toHaveBeenCalledWith({
			courseId: 1,
			requestId: id,
			fileId: extraId,
			expectedUpdatedAtMillis: 1
		})
	);
	await expect.element(page.getByText('extra.py', { exact: true })).not.toBeInTheDocument();
	await expect
		.element(page.getByRole('button', { name: 'main.py', exact: true }))
		.toBeInTheDocument();
});
