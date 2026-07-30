import {
	clickMenuAction,
	codePre,
	commentEditors,
	expectCodeVisible,
	expectCommentEditorFocused,
	mocks,
	openTreeContextMenu,
	pageData,
	renderReviewPage,
	renderReviewPageState
} from './review-workspace-browser-test-support';
import { expect, test, vi } from 'vitest';
import {
	selectElementTextWithPointer,
	waitForActiveElementWithin
} from '../../../../test-utils/browser-interactions';
import { page, userEvent } from 'vitest/browser';
import { tick } from 'svelte';
import { ANNOTATION_WORKSPACE_PREFERENCE_SCOPE } from '$lib/settings/preferences';

async function blurActiveEditor(): Promise<void> {
	const blurTarget = page.getByRole('button', { name: 'Add files' }).element() as HTMLButtonElement;
	for (let attempt = 0; attempt < 3; attempt++) {
		blurTarget.focus();
		await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
	}
	await vi.waitFor(() => expect(document.activeElement).toBe(blurTarget));
	await tick();
}

test('folder add-all/remove-all: badges tick live and kept comments surface as orphans', async () => {
	await renderReviewPageState(pageData());

	await page.getByText('Kierros 1').click();
	expect(mocks.getSubmissionFiles).not.toHaveBeenCalled();
	openTreeContextMenu('1');
	await clickMenuAction('Add all files to document');
	await expectCodeVisible();
	expect(mocks.getSubmissionFiles).toHaveBeenCalledWith(
		expect.objectContaining({
			courseId: 7,
			exerciseId: 101,
			submissionId: 5001
		})
	);

	selectElementTextWithPointer(page.getByText('def greet(name):').element());
	await expectCommentEditorFocused(1);
	await userEvent.keyboard('Needs a docstring');
	await vi.waitFor(() => {
		const weekRow = document.querySelector('[data-tree-node="1"]');
		const moduleRow = document.querySelector('[data-tree-node="1/exercise1"]');
		const fileRow = document.querySelector('[data-tree-node="1/exercise1/hello.py"]');
		expect(weekRow?.querySelector('[aria-label="1 comment"]')).toBeNull();
		expect(moduleRow?.querySelector('[aria-label="1 comment"]')).toBeNull();
		expect(fileRow?.querySelector('[aria-label="1 comment"]')).not.toBeNull();
	});

	await page.getByText('exercise1').click();
	await vi.waitFor(() => {
		const weekRow = document.querySelector('[data-tree-node="1"]');
		const moduleRow = document.querySelector('[data-tree-node="1/exercise1"]');
		expect(weekRow?.querySelector('[aria-label="1 comment"]')).toBeNull();
		expect(moduleRow?.querySelector('[aria-label="1 comment"]')).not.toBeNull();
	});

	await page.getByText('exercise1').click();
	await vi.waitFor(() => {
		const moduleRow = document.querySelector('[data-tree-node="1/exercise1"]');
		const fileRow = document.querySelector('[data-tree-node="1/exercise1/hello.py"]');
		expect(moduleRow?.querySelector('[aria-label="1 comment"]')).toBeNull();
		expect(fileRow?.querySelector('[aria-label="1 comment"]')).not.toBeNull();
	});

	openTreeContextMenu('1');
	await clickMenuAction('Remove all files from document');
	await expect.element(page.getByText('Remove hello.py?')).toBeInTheDocument();
	await page.getByRole('button', { name: 'Remove, keep comments' }).click();
	await vi.waitFor(() => {
		expect(codePre()).toBeNull();
	});
	await expect.element(page.getByText("1 comment won't be emailed")).toBeInTheDocument();
});

test('mobile: bottom bar summons the library sheet, tapping a file adds it and closing reveals the code', async () => {
	await page.viewport(390, 844);
	await renderReviewPageState(pageData());

	await page.getByRole('button', { name: '0 files in document · 0 comments' }).click();
	const dialog = page.getByRole('dialog', { name: 'Files' });
	await dialog.getByText('Kierros 1').click();
	await dialog.getByText('exercise1').click();
	await dialog.getByText('hello.py').click();

	await expect
		.element(page.getByRole('button', { name: 'In document. Select to remove' }))
		.toBeInTheDocument();
	await page.getByRole('button', { name: 'Close' }).click();

	await expectCodeVisible();
	await expect
		.element(page.getByRole('button', { name: '1 file in document · 0 comments' }))
		.toBeInTheDocument();
});

test('mobile: bottom bar adds comments, exposes undo and redo, and opens email preview', async () => {
	await page.viewport(390, 844);
	await renderReviewPageState(pageData());

	const mobileActions = page.getByRole('navigation', {
		name: 'Review actions'
	});
	const undo = mobileActions.getByRole('button', { name: 'Undo' });
	const redo = mobileActions.getByRole('button', { name: 'Redo' });
	await expect.element(undo).toBeDisabled();
	await expect.element(redo).toBeDisabled();

	await page.getByTitle('Add comment').click();
	await expectCommentEditorFocused(1);
	await blurActiveEditor();
	await expect.element(undo).toBeVisible();
	await expect.element(undo).toBeEnabled();

	await undo.click();
	await vi.waitFor(() => expect(commentEditors()).toHaveLength(0));
	await expect.element(redo).toBeEnabled();

	await redo.click();
	await vi.waitFor(() => expect(commentEditors()).toHaveLength(1));
	await expectCommentEditorFocused(1);
	await blurActiveEditor();
	const email = mobileActions.getByRole('button', { name: 'Email feedback' });
	await expect.element(email).toBeVisible();
	await email.click();
	await expect.element(page.getByRole('dialog', { name: 'Email preview' })).toBeInTheDocument();
});

const blockOrder = () =>
	Array.from(document.querySelectorAll<HTMLElement>('[data-block-id]')).map((el) =>
		el.querySelector('h2') ? 'file' : 'comment'
	);

async function setupFileAndComment() {
	await page.getByText('Kierros 1').click();
	await page.getByText('exercise1').click();
	await page.getByText('hello.py').click();
	await expectCodeVisible();
	await page.getByRole('button', { name: 'Add comment', exact: true }).click();
	await vi.waitFor(() => expect(blockOrder()).toEqual(['file', 'comment']));
}

test('up/down buttons, Alt+Arrow on the handle, and the block menu all reorder blocks', async () => {
	await renderReviewPageState(pageData());
	await setupFileAndComment();

	await page.getByRole('button', { name: 'Move up' }).click();
	await vi.waitFor(() => expect(blockOrder()).toEqual(['comment', 'file']));

	const handle = document.querySelector<HTMLElement>('[data-block-id] [data-drag-handle]')!;
	handle.focus();
	await userEvent.keyboard('{Alt>}{ArrowDown}{/Alt}');
	await vi.waitFor(() => expect(blockOrder()).toEqual(['file', 'comment']));

	await page.getByRole('button', { name: 'Block actions' }).click();
	await page.getByRole('menuitem', { name: 'Move down' }).click();
	await vi.waitFor(() => expect(blockOrder()).toEqual(['comment', 'file']));
});

const dragEvent = (type: string, dataTransfer: DataTransfer, clientX: number, clientY: number) =>
	new DragEvent(type, {
		bubbles: true,
		cancelable: true,
		clientX,
		clientY,
		dataTransfer
	});

const startFileDrag = () => {
	const handle = document.querySelector<HTMLElement>('[data-block-id] [data-drag-handle]')!;
	const rect = handle.getBoundingClientRect();
	const dataTransfer = new DataTransfer();
	handle.dispatchEvent(dragEvent('dragstart', dataTransfer, rect.x + 2, rect.y + 2));
	return { handle, rect, dataTransfer };
};

test('handle drag collapses blocks to outline bars, shows the indicator, and commits on drop', async () => {
	await renderReviewPageState(pageData());
	await setupFileAndComment();

	const { handle: fileHandle, rect: handleRect, dataTransfer } = startFileDrag();
	await vi.waitFor(() => expect(codePre()).toBeNull());
	window.dispatchEvent(dragEvent('dragend', dataTransfer, handleRect.x, handleRect.y));
	await vi.waitFor(() => {
		expect(codePre()).not.toBeNull();
		expect(blockOrder()).toEqual(['file', 'comment']);
	});

	fileHandle.dispatchEvent(
		dragEvent('dragstart', dataTransfer, handleRect.x + 2, handleRect.y + 2)
	);
	await vi.waitFor(() => expect(codePre()).toBeNull());
	const blocks = document.querySelectorAll<HTMLElement>('[data-block-id]');
	const pane = document.querySelector<HTMLElement>('#right-pane [data-scroll-region]')!;
	const adjacent =
		(blocks[0].getBoundingClientRect().bottom + blocks[1].getBoundingClientRect().top) / 2;
	pane.dispatchEvent(dragEvent('dragover', dataTransfer, handleRect.x, adjacent));
	await vi.waitFor(() =>
		expect(document.querySelector('.h-1.rounded-full.bg-primary-500')).toBeNull()
	);
	const below = blocks[blocks.length - 1].getBoundingClientRect().bottom + 4;
	pane.dispatchEvent(dragEvent('dragover', dataTransfer, handleRect.x, below));
	await vi.waitFor(() => {
		const indicator = document.querySelector('.h-1.rounded-full.bg-primary-500');
		expect(indicator).not.toBeNull();
		const last = document.querySelectorAll<HTMLElement>('[data-block-id]');
		expect(indicator!.getBoundingClientRect().top).toBeGreaterThan(
			last[last.length - 1].getBoundingClientRect().top
		);
	});
	pane.dispatchEvent(dragEvent('drop', dataTransfer, handleRect.x, below));
	await vi.waitFor(() => {
		expect(blockOrder()).toEqual(['comment', 'file']);
		expect(codePre()).not.toBeNull();
	});
});

test('dragging near the document-pane bottom auto-scrolls that pane', async () => {
	await page.viewport(1280, 300);
	await renderReviewPageState(pageData());
	await setupFileAndComment();
	await page.getByRole('button', { name: 'Add comment', exact: true }).click();
	const pane = document.querySelector<HTMLElement>('#right-pane [data-scroll-region]');
	expect(pane).not.toBeNull();
	await vi.waitFor(() => expect(pane!.scrollHeight).toBeGreaterThan(pane!.clientHeight + 100));
	pane!.scrollTop = 0;

	const { rect: handleRect, dataTransfer } = startFileDrag();
	await vi.waitFor(() => expect(codePre()).toBeNull());

	const paneRect = pane!.getBoundingClientRect();
	pane!.dispatchEvent(dragEvent('dragover', dataTransfer, handleRect.x, paneRect.bottom - 10));
	await vi.waitFor(() => expect(pane!.scrollTop).toBeGreaterThan(50));

	window.dispatchEvent(dragEvent('dragend', dataTransfer, handleRect.x, paneRect.bottom - 10));
	await vi.waitFor(() => expect(codePre()).not.toBeNull());
});

test('the file header is keyboard reachable: up from line 1, arrows rove, down returns', async () => {
	await renderReviewPageState(pageData());
	await page.getByText('Kierros 1').click();
	await page.getByText('exercise1').click();
	await page.getByText('hello.py').click();
	await expectCodeVisible();

	const pre = codePre()!;
	const line1Text = document.querySelector('.code-line[data-line="1"] .token')!.firstChild!;
	pre.focus();
	window.getSelection()!.collapse(line1Text, 2);
	await userEvent.keyboard('{ArrowUp}');
	const header = document.querySelector<HTMLElement>('[role="toolbar"][aria-label="hello.py"]')!;
	await vi.waitFor(() => expect(document.activeElement).toBe(header));

	await userEvent.keyboard('{ArrowRight}');
	await vi.waitFor(() => {
		expect(document.activeElement?.tagName).toBe('BUTTON');
		expect(header.contains(document.activeElement)).toBe(true);
	});
	const first = document.activeElement;
	await userEvent.keyboard('{ArrowRight}');
	await vi.waitFor(() => {
		expect(document.activeElement).not.toBe(first);
		expect(header.contains(document.activeElement)).toBe(true);
	});

	await userEvent.keyboard('{ArrowDown}');
	await vi.waitFor(() => {
		const sel = window.getSelection()!;
		const el =
			sel.anchorNode instanceof HTMLElement ? sel.anchorNode : sel.anchorNode?.parentElement;
		expect(el?.closest('.code-line')?.getAttribute('data-line')).toBe('1');
	});

	header.focus();
	await userEvent.keyboard('{ArrowUp}');
	await tick();
	expect(document.querySelector('[role="toolbar"][aria-label="hello.py"]')).not.toBeNull();
});

test('arrow navigation includes standalone Markdown comment blocks', async () => {
	await renderReviewPageState(pageData(), true);
	await setupFileAndComment();

	const markdown = page.getByRole('textbox', { name: 'Markdown mode' });
	await vi.waitFor(() => expect(document.activeElement).toBe(markdown.element()));
	await userEvent.keyboard('Standalone note');
	const textarea = markdown.element() as HTMLTextAreaElement;

	const pre = codePre()!;
	const line3Text = document.querySelector('.code-line[data-line="3"] .token')!.firstChild!;
	pre.focus();
	window.getSelection()!.collapse(line3Text, 0);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(textarea);
	expect(textarea.selectionStart).toBe(0);

	textarea.setSelectionRange(0, 0);
	await userEvent.keyboard('{ArrowUp}');
	const selection = window.getSelection()!;
	const selectedElement =
		selection.anchorNode instanceof HTMLElement
			? selection.anchorNode
			: selection.anchorNode?.parentElement;
	expect(selectedElement?.closest('.code-line')?.getAttribute('data-line')).toBe('3');
});

test('selection stays inside one island in the default inline comment layout', async () => {
	await renderReviewPageState(pageData());
	await setupFileAndComment();
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('Standalone note');

	const selectionStyle = getComputedStyle(document.querySelector('section.document-pane')!);
	expect(
		selectionStyle.getPropertyValue('user-select') ||
			selectionStyle.getPropertyValue('-webkit-user-select')
	).toBe('none');

	const line1 = document.querySelector('.code-line[data-line="1"] .token')!.firstChild!;
	const note = Array.from(document.querySelectorAll('.tiptap p')).find((p) =>
		p.textContent?.includes('Standalone note')
	)!.firstChild!;
	window.getSelection()!.setBaseAndExtent(line1, 0, note, 5);
	await vi.waitFor(() => {
		const sel = window.getSelection()!;
		expect(sel.toString()).toContain('def greet');
		expect(sel.toString()).not.toContain('Standalone');
		const focusEl =
			sel.focusNode instanceof Element ? sel.focusNode : (sel.focusNode!.parentElement ?? null);
		expect(focusEl?.closest('.code-block')).not.toBeNull();
	});
	window.getSelection()!.removeAllRanges();

	selectElementTextWithPointer(page.getByText('message = "Hello " + name').element());
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('Inline note');
	await vi.waitFor(() =>
		expect(document.querySelector('.code-block div[contenteditable="false"]')).not.toBeNull()
	);
	const line1again = document.querySelector('.code-line[data-line="1"] .token')!.firstChild!;
	const line3 = document.querySelector('.code-line[data-line="3"] .token')!.firstChild!;
	window.getSelection()!.setBaseAndExtent(line1again, 0, line3, 10);
	await vi.waitFor(() => {
		const sel = window.getSelection()!;
		expect(sel.toString()).toContain('def greet');
		expect(sel.toString()).not.toContain('return message');
	});
});

test('the comment rail is opt-in and uses the shared annotation rail', async () => {
	await page.viewport(1159, 863);
	await renderReviewPageState(pageData(true));
	await setupFileAndComment();
	selectElementTextWithPointer(page.getByText('message = "Hello " + name').element());
	await vi.waitFor(
		() => expect(document.querySelector('[data-annotation-rail-entry]')).not.toBeNull(),
		{ timeout: 5_000 }
	);
	await userEvent.keyboard('Rail note');

	const entry = document.querySelector<HTMLElement>('[data-annotation-rail-entry]')!;
	const rail = entry.closest('aside')!;
	const toolRail = document.querySelector<HTMLElement>('[data-document-tool-rail]')!;
	expect(rail).toHaveAttribute('aria-label', 'Comments');
	expect(rail.querySelector('h2')).toBeNull();
	expect(rail.classList.contains('overscroll-y-contain')).toBe(true);
	expect(toolRail.getBoundingClientRect().left).toBeGreaterThanOrEqual(
		rail.getBoundingClientRect().right - 1
	);
	expect(document.querySelector('.code-block div[contenteditable="false"]')).toBeNull();

	const asidePanel = rail.closest<HTMLElement>('[role="group"]')!;
	expect(toolRail.dataset.pane).toBe('aside');
	expect(toolRail.getBoundingClientRect().left).toBeGreaterThanOrEqual(
		asidePanel.getBoundingClientRect().left
	);
	expect(toolRail.getBoundingClientRect().left).toBeGreaterThanOrEqual(
		asidePanel.getBoundingClientRect().right - 8
	);
	expect(toolRail.getBoundingClientRect().right).toBeCloseTo(window.innerWidth, 0);
	(page.getByRole('button', { name: 'Hide comment rail' }).element() as HTMLButtonElement).click();
	await vi.waitFor(() =>
		expect(mocks.saveFilterPreferences).toHaveBeenCalledWith(
			ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
			{
				commentRail: false
			}
		)
	);
	await vi.waitFor(() => expect(asidePanel.getAnimations()).not.toHaveLength(0));
	await vi.waitFor(() => expect(asidePanel).not.toBeInTheDocument());

	(page.getByRole('button', { name: 'Show comment rail' }).element() as HTMLButtonElement).click();
	await expect.element(page.getByRole('group', { name: 'Comments' })).toBeVisible();
	await vi.waitFor(() =>
		expect(mocks.saveFilterPreferences).toHaveBeenLastCalledWith(
			ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
			{
				commentRail: true
			}
		)
	);
});

test('the library rail switches views and collapses or restores the sidebar', async () => {
	await page.viewport(1159, 863);
	await renderReviewPage(pageData());
	await vi.waitFor(() => expect(document.getElementById('left-pane')).not.toBeNull(), {
		timeout: 5_000
	});
	const filesButton = document.querySelector<HTMLButtonElement>('[data-library-view="files"]')!;
	const documentButton = document.querySelector<HTMLButtonElement>(
		'[data-library-view="outline"]'
	)!;
	const leftPane = document.getElementById('left-pane')!;

	documentButton.click();
	await vi.waitFor(() => expect(documentButton).toHaveAttribute('aria-pressed', 'true'));
	await expect
		.element(page.getByRole('textbox', { name: 'Filter files…' }))
		.not.toBeInTheDocument();
	expect(documentButton).toHaveAttribute('aria-pressed', 'true');

	documentButton.click();
	await vi.waitFor(() => {
		expect(leftPane.getAnimations()).not.toHaveLength(0);
	});
	const libraryRail = document.querySelector<HTMLElement>('[data-library-tool-rail]')!;
	const railLeft = libraryRail.getBoundingClientRect().left;
	await vi.waitFor(() => expect(leftPane).not.toBeInTheDocument());
	expect(libraryRail.getBoundingClientRect().left).toBeCloseTo(railLeft, 0);
	expect(documentButton).toHaveAttribute('aria-pressed', 'false');

	filesButton.click();
	let restoredPane: HTMLElement | null = null;
	await vi.waitFor(() => {
		restoredPane = document.getElementById('left-pane');
		expect(restoredPane?.getAnimations()).not.toHaveLength(0);
	});
	await expect.element(page.getByRole('textbox', { name: 'Filter files…' })).toBeVisible();
	expect(filesButton).toHaveAttribute('aria-pressed', 'true');
});

test('keeps the desktop side rails and SARIF pane at the medium breakpoint', async () => {
	await page.viewport(809, 863);
	await renderReviewPage(pageData(true));

	await vi.waitFor(() => {
		const leftPane = document.getElementById('left-pane');
		expect(leftPane).not.toBeNull();
		expect(getComputedStyle(leftPane!).display).not.toBe('none');
	});
	await expect.element(page.getByRole('group', { name: 'Comments' })).toBeVisible();
	expect(
		getComputedStyle(document.querySelector<HTMLElement>('[data-library-tool-rail]')!).display
	).toBe('flex');
	expect(
		getComputedStyle(document.querySelector<HTMLElement>('[data-document-tool-rail]')!).display
	).toBe('flex');

	await page.getByRole('button', { name: 'Edit SARIF' }).click();
	const sarifPanel = page.getByRole('group', { name: 'SARIF document' });
	await expect.element(sarifPanel).toBeVisible();
	await expect.element(sarifPanel.getByRole('button', { name: 'Close' })).not.toBeInTheDocument();
});

test('the SARIF rail button replaces comments and then closes the whole side pane', async () => {
	await page.viewport(1159, 863);
	await renderReviewPage(pageData(true));
	await setupFileAndComment();
	selectElementTextWithPointer(page.getByText('message = "Hello " + name').element());
	await vi.waitFor(
		() => expect(document.querySelector('[data-annotation-rail-entry]')).not.toBeNull(),
		{ timeout: 5_000 }
	);
	await userEvent.keyboard('Rail note');

	await page.getByRole('button', { name: 'Edit SARIF' }).click();

	const sarifPanel = page.getByRole('group', { name: 'SARIF document' });
	await expect.element(sarifPanel).toBeVisible();
	await expect
		.element(sarifPanel.getByRole('textbox', { name: 'SARIF document' }))
		.toHaveTextContent('"version": "2.1.0"');
	await expect.element(sarifPanel.getByRole('button', { name: 'Close' })).not.toBeInTheDocument();
	expect(document.querySelector('[role="dialog"]:not([hidden])')).toBeNull();
	await vi.waitFor(() => {
		expect(document.querySelector('[data-annotation-rail-entry]')).toBeNull();
		expect(document.querySelector('.code-block div[contenteditable="false"]')).not.toBeNull();
	});

	await page.getByRole('button', { name: 'Close SARIF editor' }).click();
	await expect.element(sarifPanel).not.toBeInTheDocument();
	await expect.element(page.getByRole('group', { name: 'Comments' })).not.toBeInTheDocument();
	await vi.waitFor(() => {
		expect(document.querySelector('[data-annotation-rail-entry]')).toBeNull();
		expect(document.querySelector('.code-block div[contenteditable="false"]')).not.toBeNull();
	});
	expect(mocks.saveFilterPreferences).toHaveBeenLastCalledWith(
		ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
		{ commentRail: false }
	);
});
