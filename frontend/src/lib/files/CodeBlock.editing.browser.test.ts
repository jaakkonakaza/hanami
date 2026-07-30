import {
	SOURCE,
	FILE_KEY,
	CodeBlock,
	CodeBlockPreferenceHarness,
	addWholeLineAnnotation,
	annotationId,
	annotationState,
	categoryId,
	codeLines,
	confirmButton,
	contentHtml,
	controlledEmptyAnnotationGc,
	editors,
	expect,
	newAnnotation,
	page,
	render,
	selectTextWithPointer,
	selectWholeLine,
	test,
	userEvent,
	vi,
	waitForActiveElementWithin,
	waitForEditorCount,
	waitPastAnnotationCreation
} from './code-block-browser-test-support';

test('enter splits paragraphs and heading on an empty comment does not delete it', async () => {
	const annotations = annotationState();
	const gc = controlledEmptyAnnotationGc();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange,
			emptyAnnotationGcScheduler: gc.schedule
		}
	});

	await addWholeLineAnnotation(2);
	await waitForEditorCount(1);
	await waitForActiveElementWithin('[id^="annotation-editor-"]');

	// The toolbar prevents its mousedown from stealing editor focus.
	const bold = document.querySelector<HTMLElement>(
		'[data-scope="toggle-group"] [data-part="item"]'
	)!;
	await userEvent.click(bold);
	await gc.flush();
	expect(editors()).toHaveLength(1);
	expect(document.activeElement?.closest('[id^="annotation-editor-"]')).not.toBeNull();

	// The segmented control briefly blurs the empty editor before refocusing it.
	(document.activeElement as HTMLElement).blur();
	document.querySelector<HTMLElement>('[data-scope="radio-group"] [data-part="item"]')!.click();
	await gc.flush();
	expect(editors()).toHaveLength(1);
	expect(annotations.value).toHaveLength(1);
	await waitForActiveElementWithin('[id^="annotation-editor-"]');

	await userEvent.keyboard('Title{Enter}body text');
	await vi.waitFor(() => {
		expect(contentHtml(annotations.value[0])).toContain('<h1>Title</h1>');
		expect(contentHtml(annotations.value[0])).toContain('<p>body text</p>');
	});
	expect(contentHtml(annotations.value[0]).endsWith('<p>body text</p>')).toBe(true);
});

test('question annotations do not expose staff-only controls', async () => {
	const annotations = annotationState();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			allowAnnotationStaffOnly: false,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange
		}
	});

	await addWholeLineAnnotation(2);
	await waitForEditorCount(1);
	await expect.element(page.getByText('Visible only to staff')).not.toBeInTheDocument();
});

test('arrow keys bridge between code lines and their attached comments', async () => {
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
	await userEvent.keyboard('A note');

	const pre = document.querySelector<HTMLElement>('pre.code-block')!;
	const line2Text = document.querySelector('.code-line[data-line="2"] .token')!.firstChild!;
	pre.focus();
	window.getSelection()!.collapse(line2Text, 3);
	(document.activeElement as HTMLElement).dispatchEvent(
		new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true })
	);
	await vi.waitFor(
		() =>
			expect(
				document.activeElement?.closest('[id^="annotation-editor-"]'),
				'ArrowDown from annotated code should focus its comment'
			).not.toBeNull(),
		{ timeout: 5_000 }
	);

	(document.activeElement as HTMLElement).dispatchEvent(
		new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true })
	);
	await vi.waitFor(() => {
		const sel = window.getSelection()!;
		const el =
			sel.anchorNode instanceof HTMLElement ? sel.anchorNode : sel.anchorNode?.parentElement;
		expect(el?.closest('.code-line')?.getAttribute('data-line')).toBe('3');
	});
	await vi.waitFor(
		() =>
			expect(
				document.activeElement?.closest('.code-wrapper'),
				'leaving a comment should focus the code surface'
			).not.toBeNull(),
		{ timeout: 5_000 }
	);

	document
		.querySelector<HTMLElement>('.code-wrapper')!
		.dispatchEvent(
			new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true, cancelable: true })
		);
	await vi.waitFor(
		() =>
			expect(
				document.activeElement?.closest('[id^="annotation-editor-"]'),
				'ArrowUp from code below a comment should focus that comment'
			).not.toBeNull(),
		{ timeout: 5_000 }
	);
});

test('Markdown comment arrows only leave from the absolute text boundary', async () => {
	const annotation = newAnnotation(
		{ startLine: 2, startColumn: 1, endLine: 2, endColumn: 4 },
		{ contentHtml: '<p>first line</p><p>second line</p>' }
	);
	const annotations = annotationState([annotation]);
	await render(CodeBlockPreferenceHarness, {
		props: {
			markdownMode: true,
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange
		}
	});

	const markdown = page.getByRole('textbox', { name: 'Markdown mode' });
	await expect.element(markdown).toBeInTheDocument();
	const textarea = markdown.element() as HTMLTextAreaElement;
	const pre = document.querySelector<HTMLElement>('pre.code-block')!;
	const line2Text = document.querySelector('.code-line[data-line="2"] .token')!.firstChild!;
	pre.focus();
	window.getSelection()!.collapse(line2Text, 0);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(textarea);
	expect(textarea.selectionStart).toBe(0);

	textarea.focus();
	textarea.setSelectionRange(textarea.value.length, textarea.value.length);
	await userEvent.keyboard('{ArrowUp}');
	expect(document.activeElement).toBe(textarea);

	textarea.setSelectionRange(textarea.value.length, textarea.value.length);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).not.toBe(textarea);
	const selection = window.getSelection()!;
	const selectedElement =
		selection.anchorNode instanceof HTMLElement
			? selection.anchorNode
			: selection.anchorNode?.parentElement;
	expect(selectedElement?.closest('.code-line')?.getAttribute('data-line')).toBe('3');
});

test('arrows past the first and last code line hand focus to the host', async () => {
	const annotations = annotationState();
	let topExits = 0;
	let bottomExits = 0;
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onExitTop: () => {
				topExits += 1;
			},
			onExitBottom: () => {
				bottomExits += 1;
			}
		}
	});
	await expect.element(page.getByText('def greet(name):')).toBeInTheDocument();

	const pre = document.querySelector<HTMLElement>('pre.code-block')!;
	const line2Text = document.querySelector('.code-line[data-line="2"] .token')!.firstChild!;
	pre.focus();
	window.getSelection()!.collapse(line2Text, 0);
	await userEvent.keyboard('{ArrowUp}');
	expect(topExits).toBe(0);
	await userEvent.keyboard('{ArrowUp}');
	await vi.waitFor(() => expect(topExits).toBe(1));

	pre.focus();
	window
		.getSelection()!
		.collapse(document.querySelector('.code-line[data-line="3"] .token')!.firstChild!, 0);
	await userEvent.keyboard('{ArrowDown}');
	await vi.waitFor(() => expect(bottomExits).toBe(1));

	await addWholeLineAnnotation(3);
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('Last line note');
	await userEvent.keyboard('{ArrowDown}');
	await vi.waitFor(() => expect(bottomExits).toBe(2));
});

test('highlight click focuses the editor; editor focus highlights the annotation', async () => {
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
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('A note');
	const id = annotationId(annotations.value[0]);
	const group = () => document.querySelector<HTMLElement>(`[id="a-${id}"]`)!;

	await vi.waitFor(() => expect(group().classList.contains('selected')).toBe(true));

	document.querySelector<HTMLElement>('pre.code-block')!.focus();
	await vi.waitFor(() => expect(group().classList.contains('selected')).toBe(false));

	group().querySelector<HTMLElement>('.hitarea')!.click();
	await vi.waitFor(
		() => {
			expect(document.activeElement?.closest('[id^="annotation-editor-"]')).not.toBeNull();
			expect(group().classList.contains('selected')).toBe(true);
		},
		{ timeout: 5_000 }
	);
});

test('empty annotation is garbage-collected when its editor loses focus', async () => {
	const annotations = annotationState();
	const gc = controlledEmptyAnnotationGc();
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			onAnnotationStaffOnlyChange: annotations.onStaffOnlyChange,
			emptyAnnotationGcScheduler: gc.schedule
		}
	});

	await page.getByText('def greet(name):').dblClick();
	await vi.waitFor(
		() => {
			expect(editors()).toHaveLength(1);
			expect(document.activeElement?.closest('[id^="annotation-editor-"]')).not.toBeNull();
		},
		{ timeout: 5_000 }
	);
	await userEvent.keyboard('Looks good');
	await vi.waitFor(() => expect(contentHtml(annotations.value[0])).toContain('Looks good'));
	(document.activeElement as HTMLElement).blur();
	await gc.flush();
	expect(editors()).toHaveLength(1);

	await page.getByText('return message').dblClick();
	await vi.waitFor(
		() => {
			expect(editors()).toHaveLength(2);
			expect(document.activeElement?.closest('[id^="annotation-editor-"]')).not.toBeNull();
		},
		{ timeout: 5_000 }
	);
	(document.activeElement as HTMLElement).blur();
	await gc.flush();
	await waitForEditorCount(1);
});

test('annotationDefaults stamps the active grading category onto NEW annotations', async () => {
	const annotations = annotationState();
	let active: string | null = 'Category0002';
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onAnnotationContentChange: annotations.onContentChange,
			annotationDefaults: () => (active !== null ? { categoryId: active } : {})
		}
	});

	await addWholeLineAnnotation(1);
	await vi.waitFor(() => expect(annotations.value).toHaveLength(1));
	expect(categoryId(annotations.value[0])).toBe('Category0002');
	await waitForActiveElementWithin('[id^="annotation-editor-"]');
	await userEvent.keyboard('Keep it');

	active = null;
	await addWholeLineAnnotation(3);
	await vi.waitFor(() => expect(annotations.value).toHaveLength(2));
	expect(categoryId(annotations.value[1])).toBeNull();
	expect(categoryId(annotations.value[0])).toBe('Category0002');
});

test('onSelectionChange reports the pending selection and its dismissal', async () => {
	const annotations = annotationState();
	const seen: (number | null)[] = [];
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: annotations.value,
			onSelectionChange: (selection) => seen.push(selection?.startLine ?? null)
		}
	});
	await vi.waitFor(() => expect(seen).toEqual([null]));

	await selectWholeLine(2);
	await vi.waitFor(() => expect(seen).toEqual([null, 2]));

	await confirmButton().click();
	await vi.waitFor(() => expect(seen).toEqual([null, 2, null]));
	expect(annotations.value).toHaveLength(1);
});

// cornerStyles is unit-tested directly; this covers the wiring from measured text to drawn pieces.
test('multi-line highlight measures its pieces against the rendered lines', async () => {
	const source = ['aaaa', 'aaaa', '', 'aaaa', 'aaaaaaaa'];
	const annotations = annotationState([
		newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 5, endColumn: source[4].length + 1 },
			{ id: 'StairNote001', contentHtml: '<p>staircase</p>' }
		)
	]);
	await render(CodeBlock, {
		props: { lines: codeLines(source), fileKey: FILE_KEY, annotations: annotations.value }
	});

	let pieces: HTMLElement[] = [];
	await vi.waitFor(() => {
		pieces = [...document.querySelectorAll<HTMLElement>('[id="a-StairNote001"] .hitarea')];
		expect(pieces.length).toBeGreaterThan(0);
	});

	const lineTop = (line: number) =>
		document.querySelector<HTMLElement>(`.code-line[data-line="${line}"]`)!.getBoundingClientRect()
			.top;

	// The first piece covers line 1's tail and the last covers line 5's head.
	expect(Math.abs(pieces[0].getBoundingClientRect().top - lineTop(1))).toBeLessThan(2);
	const last = pieces[pieces.length - 1].getBoundingClientRect();
	expect(Math.abs(last.top - lineTop(5))).toBeLessThan(2);

	// Line 5 is the widest, so the final piece extends past the first.
	expect(last.right).toBeGreaterThan(pieces[0].getBoundingClientRect().right);

	// The staircase steps outward, so at least one concave fillet is drawn.
	expect(document.querySelectorAll('[id="a-StairNote001"] .fillet').length).toBeGreaterThan(0);
});

test('read-only mode renders comments as static HTML with no editors', async () => {
	const annotations = annotationState([
		newAnnotation(
			{ startLine: 2, startColumn: 1, endLine: 2, endColumn: SOURCE[1].length + 1 },
			{ id: 'ReadOnly0001', contentHtml: '<p>Nice work here</p>' }
		)
	]);
	await render(CodeBlock, {
		props: { lines: codeLines(SOURCE), annotations: annotations.value, annotatable: false }
	});

	await expect.element(page.getByText('Nice work here')).toBeInTheDocument();
	expect(editors()).toHaveLength(0);

	const wrapper = document.querySelector<HTMLElement>('.editor-wrapper')!;
	expect(wrapper.dataset.annotationId).toBe('ReadOnly0001');
	expect(wrapper.querySelector('[contenteditable]')).toBeNull();

	document.querySelector<HTMLElement>('.annotation-group .hitarea')!.click();
	await vi.waitFor(() =>
		expect(document.querySelector('.annotation-group')!.classList.contains('selected')).toBe(true)
	);
	expect(editors()).toHaveLength(0);
	expect(annotations.value).toHaveLength(1);
});

test('read-only mode disables annotation creation', async () => {
	const annotations = annotationState([
		newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 1, endColumn: SOURCE[0].length + 1 },
			{ id: 'ReadOnly0001', contentHtml: '<p>read only</p>' }
		)
	]);
	await render(CodeBlock, {
		props: { lines: codeLines(SOURCE), annotations: annotations.value, annotatable: false }
	});
	await expect.element(page.getByText('def greet(name):')).toBeInTheDocument();

	const pre = document.querySelector<HTMLElement>('pre.code-block')!;
	expect(pre.getAttribute('contenteditable')).toBe('false');
	expect(document.querySelectorAll('.gutter-line')).toHaveLength(0);

	const wrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	const lineText = (n: number) =>
		document.querySelector(`.code-line[data-line="${n}"] .token`)!.firstChild!;
	selectTextWithPointer(lineText(2), 0, lineText(2), 5, wrapper);
	await waitPastAnnotationCreation();
	expect(annotations.value).toHaveLength(1);
	expect(editors()).toHaveLength(0);

	await page.getByText('return message').dblClick();
	await waitPastAnnotationCreation();
	expect(annotations.value).toHaveLength(1);
	expect(editors()).toHaveLength(0);
});

test('read-only mode renders no comment box for an empty annotation', async () => {
	const annotations = annotationState([
		newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 4 },
			{
				id: 'EmptyNote001',
				contentHtml: '<p></p>'
			}
		),
		newAnnotation(
			{ startLine: 2, startColumn: 1, endLine: 2, endColumn: 4 },
			{
				id: 'RealNote0001',
				contentHtml: '<p>Real note</p>'
			}
		)
	]);
	await render(CodeBlock, {
		props: { lines: codeLines(SOURCE), annotations: annotations.value, annotatable: false }
	});

	await expect.element(page.getByText('Real note')).toBeInTheDocument();
	const wrapperFor = (id: string) =>
		document.querySelector<HTMLElement>(`.editor-wrapper[data-annotation-id="${id}"]`);
	expect(wrapperFor('EmptyNote001')?.children.length ?? 0).toBe(0);
	expect(wrapperFor('RealNote0001')?.querySelector('.prose')).not.toBeNull();
});

test('keeps the annotation overlay from making the code wrapper scroll', async () => {
	const source = ['aaaa', 'aaaa', '', 'aaaa', 'aaaaaaaa'];
	const annotations = annotationState([
		newAnnotation(
			{ startLine: 1, startColumn: 2, endLine: 5, endColumn: source[4].length + 1 },
			{ id: 'Overflow0001', contentHtml: '<p>probe</p>' }
		)
	]);
	await render(CodeBlock, {
		props: { lines: codeLines(source), fileKey: FILE_KEY, annotations: annotations.value }
	});

	await vi.waitFor(() =>
		expect(document.querySelectorAll('[id="a-Overflow0001"] .hitarea').length).toBeGreaterThan(0)
	);

	const wrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	expect(wrapper.scrollHeight).toBeLessThanOrEqual(wrapper.clientHeight);
});
