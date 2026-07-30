import {
	SOURCE,
	FILE_KEY,
	CodeBlock,
	addWholeLineAnnotation,
	annotationId,
	annotationState,
	codeLines,
	confirmButton,
	controlledEmptyAnnotationGc,
	dispatchCodeKeydown,
	editors,
	endLine,
	expect,
	newAnnotation,
	page,
	regionOf,
	render,
	selectTextWithPointer,
	selectWholeLine,
	startLine,
	stubCoarsePointer,
	test,
	userEvent,
	vi,
	waitForActiveElementWithin,
	waitForEditorCount,
	waitPastAnnotationCreation
} from './code-block-browser-test-support';
import { annotationToSarifResult } from '$lib/annotations/sarif';
import { sourceExcerptForRegion } from '$lib/static-code/source-excerpt';

test('applies the generated syntax palette to rendered tokens', async () => {
	await render(CodeBlock, {
		props: {
			lines: codeLines(['def greet(name):']),
			annotations: []
		}
	});

	const token = document.querySelector<HTMLElement>('.token.syntax-0')!;
	expect(getComputedStyle(token).color).toBe('rgb(31, 35, 40)');
});

test('fine pointer: double-click selection auto-creates an annotation', async () => {
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	await page.getByText('def greet(name):').dblClick();
	await waitForEditorCount(1);
	expect(annotations.value).toHaveLength(1);
	expect(startLine(annotations.value[0])).toBe(1);

	// The host deliberately provides no positioned ancestor.
	const root = document.querySelector<HTMLElement>('.codeblock-root')!;
	const editorWrapper = document.querySelector<HTMLElement>('.editor-wrapper')!;
	expect(root.contains(editorWrapper.offsetParent)).toBe(true);
	const line1 = document.querySelector<HTMLElement>('.code-line[data-line="1"]')!;
	// One line pitch below line 1, not one line *box*: `.code-line` is inline, so its own box is the
	// font's content area and is taller than the pitch.
	const pitch = parseFloat(getComputedStyle(line1).lineHeight);
	expect(editorWrapper.getBoundingClientRect().top - line1.getBoundingClientRect().top).toBeCloseTo(
		pitch,
		1
	);
});

test('fine pointer: disabled auto-create keeps the selection for explicit confirmation', async () => {
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			pointerSelectionComments: false,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	await page.getByText('def greet(name):').dblClick();
	await waitPastAnnotationCreation();
	expect(editors()).toHaveLength(0);
	expect(annotations.value).toHaveLength(0);
	await expect.element(confirmButton()).toBeInTheDocument();

	await confirmButton().click();
	await waitForEditorCount(1);
	expect(annotations.value).toHaveLength(1);
});

test('tabbed selections keep raw source and SARIF columns aligned', async () => {
	const source = codeLines(['\treturn value']);
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: source,
			fileKey: FILE_KEY,
			annotations: annotations.value,
			pointerSelectionComments: false,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	const token = document.querySelector<HTMLElement>('.code-line .token')!;
	expect(token.textContent).toBe('\treturn value');
	expect(getComputedStyle(document.querySelector<HTMLElement>('pre.code-block')!).tabSize).toBe(
		'2'
	);
	const text = token.firstChild!;
	window.getSelection()!.setBaseAndExtent(text, 1, text, 7);
	document
		.querySelector<HTMLElement>('pre.code-block')!
		.dispatchEvent(new KeyboardEvent('keyup', { key: 'Shift', bubbles: true }));

	await expect.element(confirmButton()).toBeInTheDocument();
	await confirmButton().click();
	await waitForEditorCount(1);
	const annotation = annotations.value[0];
	expect(regionOf(annotation)).toEqual({
		startLine: 1,
		startColumn: 2,
		endLine: 1,
		endColumn: 8
	});

	annotation.markdown = 'Keep this return.';
	const excerpt = sourceExcerptForRegion(source, annotation.region);
	expect(excerpt).toMatchObject({ firstLine: 1, text: '\treturn value' });
	const result = annotationToSarifResult(FILE_KEY, annotation, excerpt!);
	expect(result.locations?.[0].physicalLocation.region?.snippet).toEqual({ text: 'return' });
});

test('external comments leave code compact and activate through the host', async () => {
	const annotations = annotationState();
	annotations.value.push(
		newAnnotation(
			{ startLine: 2, startColumn: 5, endLine: 2, endColumn: 12 },
			{ id: 'RailNote0001', contentHtml: '<p>A rail comment</p>' }
		)
	);
	const onAnnotationActivate = vi.fn();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			externalAnnotationIds: new Set(['RailNote0001']),
			onAnnotationActivate
		}
	});

	expect(document.querySelector('.editor-wrapper')).toBeNull();
	expect(document.querySelector('.code-block div[contenteditable="false"]')).toBeNull();
	await userEvent.click(document.querySelector<HTMLButtonElement>('#a-RailNote0001 .hitarea')!);
	expect(onAnnotationActivate).toHaveBeenCalledWith('RailNote0001');
});

test('a multiline annotation exposes one contextual keyboard control', async () => {
	const annotations = annotationState();
	annotations.value.push(
		newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 3, endColumn: 4 },
			{ id: 'MultiLine001', contentHtml: '<p>Across lines</p>' }
		)
	);
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			externalAnnotationIds: new Set(['MultiLine001'])
		}
	});

	const group = document.querySelector<HTMLElement>('#a-MultiLine001')!;
	expect(group.querySelectorAll('button.hitarea')).toHaveLength(1);
	// First line's tail, one block for the middle, last line's head.
	expect(group.querySelectorAll('.hitarea')).toHaveLength(3);
	expect(group.querySelector('button.hitarea')).toHaveAccessibleName(/1–3/);
});

test('a multiline annotation highlights an empty row', async () => {
	const annotations = annotationState();
	annotations.value.push(
		newAnnotation(
			{ startLine: 1, startColumn: 2, endLine: 3, endColumn: 7 },
			{ id: 'EmptyRow0001', contentHtml: '<p>Across an empty row</p>' }
		)
	);
	await render(CodeBlock, {
		props: {
			lines: codeLines([' first line', '', ' last line']),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			externalAnnotationIds: new Set(['EmptyRow0001'])
		}
	});

	await vi.waitFor(() => {
		const pieces = document.querySelectorAll<HTMLElement>('#a-EmptyRow0001 .hitarea');
		expect(pieces).toHaveLength(3);
		const emptyLine = document
			.querySelector<HTMLElement>('.code-line[data-line="2"] .code-content')!
			.getBoundingClientRect();
		const emptyPiece = pieces[1].getBoundingClientRect();
		expect(emptyPiece.top).toBeCloseTo(emptyLine.top, 1);
		expect(emptyPiece.left).toBeCloseTo(emptyLine.left, 1);
		expect(emptyPiece.right).toBeGreaterThan(pieces[0].getBoundingClientRect().left);
	});
});

test('renders inline and external annotations together', async () => {
	const annotations = annotationState();
	annotations.value.push(
		newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 4 },
			{ id: 'InlineNote01', contentHtml: '<p>Inline</p>' }
		),
		newAnnotation(
			{ startLine: 2, startColumn: 5, endLine: 2, endColumn: 12 },
			{ id: 'RailNote0001', contentHtml: '<p>External</p>' }
		)
	);
	const onAnnotationActivate = vi.fn();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			externalAnnotationIds: new Set(['RailNote0001']),
			onAnnotationActivate
		}
	});

	await waitForEditorCount(1);
	expect(document.querySelector('[data-annotation-id="InlineNote01"]')).not.toBeNull();
	expect(document.querySelector('[data-annotation-id="RailNote0001"]')).toBeNull();
	expect(document.querySelector('.code-block div[contenteditable="false"]')).not.toBeNull();
	await userEvent.click(document.querySelector<HTMLButtonElement>('#a-RailNote0001 .hitarea')!);
	expect(onAnnotationActivate).toHaveBeenCalledWith('RailNote0001');
});

test('coarse pointer: selectionchange offers an explicit confirm, never auto-creates', async () => {
	stubCoarsePointer();
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	const pre = document.querySelector<HTMLElement>('pre.code-block')!;
	expect(pre.getAttribute('contenteditable')).toBe('false');

	const firstLineText = document.querySelector('.code-line .token')!.firstChild!;
	window.getSelection()!.setBaseAndExtent(firstLineText, 4, firstLineText, 9);

	await expect.element(confirmButton()).toBeInTheDocument();
	const selectionAction = document.querySelector<HTMLElement>('[data-selection-actions]')!;
	expect(getComputedStyle(selectionAction).position).toBe('fixed');
	expect(selectionAction.tagName).toBe('BUTTON');
	expect(selectionAction.querySelector('svg')).not.toBeNull();
	expect(selectionAction.querySelector('kbd')?.textContent?.trim()).toBe('⏎');
	expect(editors()).toHaveLength(0);
	expect(annotations.value).toHaveLength(0);

	window.getSelection()!.removeAllRanges();
	await expect.element(confirmButton()).not.toBeInTheDocument();

	window.getSelection()!.setBaseAndExtent(firstLineText, 4, firstLineText, 9);
	await expect.element(confirmButton()).toBeInTheDocument();
	await confirmButton().click();
	await waitForEditorCount(1);
	expect(regionOf(annotations.value[0])).toEqual({
		startLine: 1,
		startColumn: 5,
		endLine: 1,
		endColumn: 10
	});
});

test('grading selection offers an empty comment or the phrase picker', async () => {
	const annotations = annotationState();
	const onSelectPhrase = vi.fn();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onSelectPhrase
		}
	});

	await selectWholeLine(2);
	await expect.element(page.getByRole('button', { name: 'Empty comment' })).toBeInTheDocument();
	await expect.element(page.getByRole('button', { name: 'Select phrase' })).toBeInTheDocument();
	const actionGroup = document.querySelector<HTMLElement>('[data-selection-actions]')!;
	const actionButtons = Array.from(actionGroup.querySelectorAll('button'));
	const actionGroupRect = actionGroup.getBoundingClientRect();
	expect(actionButtons).toHaveLength(2);
	expect(actionGroupRect.left).toBeGreaterThanOrEqual(0);
	expect(actionGroupRect.right).toBeLessThanOrEqual(window.innerWidth);
	expect(actionButtons.every((button) => button.querySelector('svg') !== null)).toBe(true);
	expect(actionButtons.map((button) => button.querySelector('kbd')?.textContent?.trim())).toEqual([
		'⏎',
		expect.stringMatching(/^[⌘^]⏎$/)
	]);
	expect(
		actionButtons.every(
			(button) =>
				getComputedStyle(button).borderRadius === getComputedStyle(actionGroup).borderRadius
		)
	).toBe(true);

	dispatchCodeKeydown({ key: 'Enter', metaKey: true });
	expect(onSelectPhrase).toHaveBeenCalledOnce();
	expect(annotations.value).toHaveLength(0);

	dispatchCodeKeydown({ key: 'Enter' });
	await vi.waitFor(() => expect(annotations.value).toHaveLength(1));
	expect(startLine(annotations.value[0])).toBe(2);
});

test('a comment can be moved to a newly selected code range or cancelled', async () => {
	const annotations = annotationState();
	const gc = controlledEmptyAnnotationGc();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			emptyAnnotationGcScheduler: gc.schedule
		}
	});
	await addWholeLineAnnotation(1);
	await vi.waitFor(
		() => {
			expect(annotations.value).toHaveLength(1);
			const wrapper = document.querySelector<HTMLElement>('[data-annotation-id]');
			expect(wrapper?.contains(document.activeElement)).toBe(true);
		},
		{ timeout: 5_000 }
	);
	const movingId = annotationId(annotations.value[0]);
	const editorWrapper = () =>
		document.querySelector<HTMLElement>(`[data-annotation-id="${CSS.escape(movingId)}"]`);
	const annotationHighlight = () => document.getElementById(`a-${movingId}`);
	const startMove = async () => {
		await page.getByRole('button', { name: 'Comment actions' }).click();
		const moveComment = await vi.waitFor(() => {
			const item = [...document.querySelectorAll<HTMLButtonElement>('[role="menuitem"]')].find(
				(candidate) =>
					candidate.textContent?.trim() === 'Move comment' && candidate.checkVisibility()
			);
			expect(item).toBeDefined();
			return item!;
		});
		moveComment.click();
		await expect.element(page.getByRole('button', { name: 'Confirm', exact: true })).toBeVisible();
	};

	await startMove();
	const confirmMove = page.getByRole('button', { name: 'Confirm', exact: true });
	await expect.element(confirmMove).toBeDisabled();
	expect(editorWrapper()).toBeNull();
	expect(annotationHighlight()).toBeNull();
	await gc.flush();
	expect(annotations.value).toHaveLength(1);
	const moveActionsRect = document
		.querySelector<HTMLElement>('[data-selection-actions]')!
		.getBoundingClientRect();
	expect(moveActionsRect.left).toBeGreaterThanOrEqual(0);
	expect(moveActionsRect.right).toBeLessThanOrEqual(window.innerWidth);
	expect(
		Array.from(document.querySelectorAll('[data-selection-actions] kbd')).map((hint) =>
			hint.textContent?.trim()
		)
	).toEqual(['⏎', 'Esc']);

	await selectWholeLine(1);
	await expect.element(confirmMove).toBeEnabled();
	dispatchCodeKeydown({ key: 'Enter' });
	expect(startLine(annotations.value[0])).toBe(1);
	await expect.element(confirmMove).not.toBeInTheDocument();
	expect(annotations.value).toHaveLength(1);
	await gc.flush();
	expect(annotations.value).toHaveLength(1);
	await vi.waitFor(() => expect(editorWrapper()).not.toBeNull());

	await startMove();
	expect(editorWrapper()).toBeNull();
	await selectWholeLine(3);
	await expect.element(confirmMove).toBeEnabled();
	window.getSelection()!.removeAllRanges();
	await expect.element(confirmMove).toBeDisabled();
	await selectWholeLine(3);
	await expect.element(confirmMove).toBeEnabled();
	dispatchCodeKeydown({ key: 'Enter' });
	expect(annotations.value).toHaveLength(1);
	expect(startLine(annotations.value[0])).toBe(3);
	expect(endLine(annotations.value[0])).toBe(3);

	await startMove();
	dispatchCodeKeydown({ key: 'Escape' });
	expect(startLine(annotations.value[0])).toBe(3);
	await expect.element(confirmMove).not.toBeInTheDocument();
	await waitForEditorCount(1);
	await vi.waitFor(() => expect(editorWrapper()?.contains(document.activeElement)).toBe(true), {
		timeout: 5_000
	});
	expect(annotationHighlight()).not.toBeNull();
	await gc.flush();
	expect(annotations.value).toHaveLength(1);
	document.querySelector<HTMLElement>('.code-wrapper')!.focus();
	await gc.flush();
	expect(editorWrapper()).toBeNull();
});

test('overlays stay anchored across DOM moves', async () => {
	const annotations = annotationState();
	const screen = await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange
		}
	});
	await addWholeLineAnnotation(2);
	await vi.waitFor(
		() => {
			expect(editors()).toHaveLength(1);
			expect(document.activeElement?.closest('[id^="annotation-editor-"]')).not.toBeNull();
		},
		{ timeout: 5_000 }
	);
	await userEvent.keyboard('Anchored comment');

	const alignments = () => {
		const line2 = document
			.querySelector<HTMLElement>('.code-line[data-line="2"]')!
			.getBoundingClientRect();
		const editor = document.querySelector<HTMLElement>('.editor-wrapper')!.getBoundingClientRect();
		const highlight = document
			.querySelector<HTMLElement>('.annotation-group')!
			.getBoundingClientRect();
		return {
			editor: editor.top - line2.bottom,
			highlight: highlight.top - line2.top
		};
	};
	let offsets = alignments();
	expect(Math.abs(offsets.editor)).toBeLessThan(1);
	expect(Math.abs(offsets.highlight)).toBeLessThan(2);

	// Simulate a keyed reorder by moving the block to a different parent.
	const newHome = document.createElement('div');
	newHome.style.paddingTop = '150px';
	document.body.append(newHome);
	newHome.append(screen.container as HTMLElement);
	offsets = alignments();
	expect(Math.abs(offsets.editor)).toBeLessThan(1);
	expect(Math.abs(offsets.highlight)).toBeLessThan(2);

	await addWholeLineAnnotation(3);
	await vi.waitFor(() => expect(annotations.value).toHaveLength(2));
	expect(startLine(annotations.value[1])).toBe(3);
	expect(endLine(annotations.value[1])).toBe(3);

	document.body.append(screen.container as HTMLElement);
	newHome.remove();
});

test('mouse selections clamp to the block and stop at inline comments, wherever released', async () => {
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	await addWholeLineAnnotation(2);
	await waitForEditorCount(1);
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('First note');
	await vi.waitFor(() =>
		expect(document.querySelector('.code-block div[contenteditable="false"]')).not.toBeNull()
	);

	const wrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	const lineText = (n: number) =>
		document.querySelector(`.code-line[data-line="${n}"] .token`)!.firstChild!;

	selectTextWithPointer(lineText(1), 0, lineText(3), 5, wrapper);
	await vi.waitFor(() => expect(annotations.value).toHaveLength(2));
	expect(startLine(annotations.value[1])).toBe(1);
	expect(endLine(annotations.value[1])).toBe(2);
	expect(window.getSelection()!.toString()).not.toContain('return message');
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('Second note');

	selectTextWithPointer(lineText(3), 0, document.body, document.body.childNodes.length, wrapper);
	await vi.waitFor(() => expect(annotations.value).toHaveLength(3));
	expect(startLine(annotations.value[2])).toBe(3);
	expect(endLine(annotations.value[2])).toBe(3);
});

test('a multi-line highlight follows its lines when an inline comment splits them', async () => {
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	const wrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	const lineText = (n: number) =>
		document.querySelector(`.code-line[data-line="${n}"] .token`)!.firstChild!;

	selectTextWithPointer(lineText(1), 0, lineText(2), 5, wrapper);
	await vi.waitFor(() => expect(annotations.value).toHaveLength(1));
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('Spanning comment');

	await addWholeLineAnnotation(1);
	await waitForEditorCount(2);
	await vi.waitFor(
		() =>
			expect(
				document.activeElement?.closest(
					`[id="annotation-editor-${annotationId(annotations.value[1])}"]`
				)
			).not.toBeNull(),
		{ timeout: 5_000 }
	);
	await userEvent.keyboard('Inline comment');

	await vi.waitFor(() => {
		const rows = document.querySelectorAll<HTMLElement>(
			`[id="a-${annotationId(annotations.value[0])}"] .hitarea`
		);
		expect(rows).toHaveLength(2);
		const row2 = rows[1].getBoundingClientRect();
		const line2 = document
			.querySelector<HTMLElement>('.code-line[data-line="2"]')!
			.getBoundingClientRect();
		expect(Math.abs(row2.top - line2.top)).toBeLessThan(2);
		const editorB = document
			.querySelector<HTMLElement>(`[data-annotation-id="${annotationId(annotations.value[1])}"]`)!
			.getBoundingClientRect();
		expect(row2.top).toBeGreaterThanOrEqual(editorB.bottom - 4);
	});
});

test('two comments ending on the same line stack with the first one on top', async () => {
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	await addWholeLineAnnotation(2);
	await waitForEditorCount(1);
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('First comment');

	await addWholeLineAnnotation(2);
	await waitForEditorCount(2);
	await vi.waitFor(
		() =>
			expect(
				document.activeElement?.closest(
					`[id="annotation-editor-${annotationId(annotations.value[1])}"]`
				)
			).not.toBeNull(),
		{ timeout: 5_000 }
	);
	await userEvent.keyboard('Second comment');

	await vi.waitFor(() => {
		const wrappers = Array.from(document.querySelectorAll<HTMLElement>('.editor-wrapper'));
		expect(wrappers).toHaveLength(2);
		const [first, second] = wrappers;
		expect(first.dataset.annotationId).toBe(annotationId(annotations.value[0]));
		expect(second.dataset.annotationId).toBe(annotationId(annotations.value[1]));
		expect(second.offsetTop).toBe(first.offsetTop + first.offsetHeight);
		const spacer = document.querySelector<HTMLElement>('.code-block div[contenteditable="false"]')!;
		expect(spacer.offsetHeight).toBe(first.offsetHeight + second.offsetHeight);
	});
});

test('an annotation referencing lines beyond the file renders clamped instead of crashing', async () => {
	const annotations = annotationState();
	annotations.value.push(
		newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 99, endColumn: 2 },
			{
				id: 'BrokenNote01',
				contentHtml: '<p>stale</p>'
			}
		)
	);
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	await expect.element(page.getByText('def greet(name):')).toBeInTheDocument();
	await waitForEditorCount(1);
	const wrapper = document.querySelector<HTMLElement>('.editor-wrapper')!;
	expect(Number(wrapper.dataset.line)).toBe(SOURCE.length);
});
