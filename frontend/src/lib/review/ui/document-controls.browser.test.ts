import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import { ReviewState } from '$lib/review/review-state.svelte';
import PublicationDialog from './PublicationDialog.svelte';
import SarifEditorPanel from './SarifEditorPanel.svelte';

function createReview({ published = false } = {}) {
	const saveDocument = vi.fn().mockResolvedValue({ success: true, documentId: 'review-1' });
	const review = new ReviewState({
		courseId: 7,
		studentId: '42',
		lang: 'en',
		documentId: 'review-1',
		openSource: 'blocks',
		document: {
			studentId: '42',
			title: 'Week 1 feedback',
			sharedWithStudent: published,
			blocks: [],
			fileAnnotations: {}
		},
		loadFiles: vi.fn(),
		saveDocument
	});
	return { review, saveDocument };
}

async function replaceEditorText(value: string, replacement: string) {
	const editor = page.getByRole('textbox', { name: 'SARIF document' });
	const source = (editor.element() as HTMLElement).innerText;
	expect(source).toContain(value);
	await editor.fill(source.replace(value, replacement));
}

beforeEach(async () => {
	await page.viewport(960, 720);
});

test('shows the current document as highlighted SARIF without page overflow', async () => {
	const { review } = createReview();
	await render(SarifEditorPanel, { props: { review, onclose: vi.fn() } });

	const viewer = page.getByRole('textbox', { name: 'SARIF document' });
	await expect.element(viewer).toHaveTextContent('"version": "2.1.0"');
	await expect.element(viewer).toHaveTextContent('Week 1 feedback');
	review.title = 'Revised feedback';
	await expect.element(viewer).toHaveTextContent('Revised feedback');
	await expect.element(page.getByRole('button', { name: 'Export SARIF' })).toBeVisible();
	const gutterLine = document.querySelector<HTMLElement>(
		'.sarif-editor-panel .cm-lineNumbers .cm-gutterElement'
	);
	const codeLine = document.querySelector<HTMLElement>('.sarif-editor-panel .cm-line');
	expect(gutterLine).not.toBeNull();
	expect(codeLine).not.toBeNull();
	expect(getComputedStyle(gutterLine!).minWidth).toBe('40px');
	expect(getComputedStyle(codeLine!).paddingLeft).toBe('8px');
	expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth);
});

test('validates edits in real time and restores the generated document', async () => {
	const { review } = createReview();
	await render(SarifEditorPanel, { props: { review, onclose: vi.fn() } });

	const viewer = page.getByRole('textbox', { name: 'SARIF document' });
	await viewer.fill('{');
	await expect.element(page.getByText(/Invalid JSON:/)).toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Save changes' })).toBeDisabled();
	await page.getByRole('button', { name: 'Restore' }).click();
	await expect.element(viewer).toHaveTextContent('"version": "2.1.0"');
	await expect.element(page.getByText('Valid SARIF 2.1.0')).toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Restore' })).not.toBeInTheDocument();

	await replaceEditorText('$schema', '$schemawdwadawdawda');
	await expect
		.element(page.getByText(/\$\.\$schemawdwadawdawda: is not a recognized/))
		.toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Save changes' })).toBeDisabled();
});

test('does not overwrite document edits made while SARIF has unsaved changes', async () => {
	const { review } = createReview();
	await render(SarifEditorPanel, { props: { review, onclose: vi.fn() } });
	const viewer = page.getByRole('textbox', { name: 'SARIF document' });

	await replaceEditorText('Week 1 feedback', 'Edited through SARIF');
	review.title = 'Edited inline';

	await expect
		.element(
			page.getByText(
				'The document changed while SARIF had unsaved edits. Reload SARIF to keep the newer document changes.'
			)
		)
		.toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Save changes' })).toBeDisabled();
	await page.getByRole('button', { name: 'Reload SARIF from document' }).click();
	await expect.element(viewer).toHaveTextContent('Edited inline');
	await expect.element(viewer).not.toHaveTextContent('Edited through SARIF');
});

test('saves valid SARIF edits into the live document', async () => {
	const { review, saveDocument } = createReview();
	await render(SarifEditorPanel, { props: { review, onclose: vi.fn() } });

	const viewer = page.getByRole('textbox', { name: 'SARIF document' });
	await expect.element(viewer).toHaveTextContent('Week 1 feedback');
	await replaceEditorText('Week 1 feedback', 'Edited through SARIF');
	await expect.element(page.getByText('Unsaved changes')).toBeVisible();
	await page.getByRole('button', { name: 'Save changes' }).click();

	await vi.waitFor(() => expect(saveDocument).toHaveBeenCalledOnce());
	expect(review.title).toBe('Edited through SARIF');
	expect(saveDocument.mock.calls[0][0].document.title).toBe('Edited through SARIF');
	await expect.element(page.getByRole('button', { name: 'Save changes' })).not.toBeInTheDocument();
	await expect
		.element(
			page.getByText(
				'The document changed while SARIF had unsaved edits. Reload SARIF to keep the newer document changes.'
			)
		)
		.not.toBeInTheDocument();

	await replaceEditorText('Edited through SARIF', 'Saved twice');
	await expect.element(page.getByRole('button', { name: 'Save changes' })).toBeEnabled();
	await page.getByRole('button', { name: 'Save changes' }).click();
	await vi.waitFor(() => expect(saveDocument).toHaveBeenCalledTimes(2));
	expect(saveDocument.mock.calls[1][0].document.title).toBe('Saved twice');
});

test('keeps edits made while a SARIF save is in flight unsaved', async () => {
	let finishSave: ((value: { success: true; documentId: string }) => void) | undefined;
	const { review, saveDocument } = createReview();
	saveDocument.mockImplementation(
		() =>
			new Promise((resolve) => {
				finishSave = resolve;
			})
	);
	await render(SarifEditorPanel, { props: { review, onclose: vi.fn() } });

	const viewer = page.getByRole('textbox', { name: 'SARIF document' });
	await expect.element(viewer).toHaveTextContent('Week 1 feedback');
	await replaceEditorText('Week 1 feedback', 'First edit');
	await page.getByRole('button', { name: 'Save changes' }).click();
	await vi.waitFor(() => expect(saveDocument).toHaveBeenCalledOnce());
	await replaceEditorText('First edit', 'Second edit');
	finishSave?.({ success: true, documentId: 'review-1' });

	await expect.element(page.getByText('Unsaved changes')).toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Save changes' })).toBeVisible();
});

test('restores the live document when the side pane unmounts after a failed save', async () => {
	const { review, saveDocument } = createReview();
	saveDocument.mockResolvedValueOnce({ success: false, conflict: false });
	const view = await render(SarifEditorPanel, {
		props: { review, onclose: vi.fn(), showClose: false }
	});

	await replaceEditorText('Week 1 feedback', 'Failed SARIF edit');
	await page.getByRole('button', { name: 'Save changes' }).click();
	await expect.element(page.getByText('Saving failed')).toBeVisible();
	expect(review.title).toBe('Failed SARIF edit');

	await view.unmount();
	expect(review.title).toBe('Week 1 feedback');
});

test('cannot close the SARIF panel while a save is in flight', async () => {
	let finishSave: ((value: { success: true; documentId: string }) => void) | undefined;
	const { review, saveDocument } = createReview();
	saveDocument.mockImplementation(
		() =>
			new Promise((resolve) => {
				finishSave = resolve;
			})
	);
	const onclose = vi.fn();
	await render(SarifEditorPanel, { props: { review, onclose } });

	await replaceEditorText('Week 1 feedback', 'Saved before close');
	await page.getByRole('button', { name: 'Save changes' }).click();
	await vi.waitFor(() => expect(saveDocument).toHaveBeenCalledOnce());

	const close = page.getByRole('button', { name: 'Close' });
	await expect.element(close).toBeDisabled();
	expect(review.title).toBe('Saved before close');
	expect(onclose).not.toHaveBeenCalled();

	finishSave?.({ success: true, documentId: 'review-1' });
	await expect.element(close).toBeEnabled();
	await close.click();
	expect(onclose).toHaveBeenCalledOnce();
	expect(review.title).toBe('Saved before close');
});

test.each([
	{ initiallyPublished: false, target: true, button: 'Publish feedback' },
	{ initiallyPublished: true, target: false, button: 'Unpublish feedback' }
])(
	'$button saves the explicit publication state',
	async ({ initiallyPublished, target, button }) => {
		const { review, saveDocument } = createReview({ published: initiallyPublished });
		const onclose = vi.fn();
		await render(PublicationDialog, { props: { review, published: target, onclose } });

		await page.getByRole('button', { name: button }).click();
		await vi.waitFor(() => expect(saveDocument).toHaveBeenCalledOnce());
		expect(review.sharedWithStudent).toBe(target);
		expect(saveDocument.mock.calls[0][0].document.sharedWithStudent).toBe(target);
		expect(onclose).toHaveBeenCalledOnce();
	}
);

test('rolls publication state back when persistence fails', async () => {
	const { review, saveDocument } = createReview({ published: false });
	saveDocument.mockRejectedValueOnce(new Error('offline'));
	const onclose = vi.fn();
	await render(PublicationDialog, { props: { review, published: true, onclose } });

	await page.getByRole('button', { name: 'Publish feedback' }).click();
	await expect
		.element(
			page.getByText('Could not save the publication status. Check your connection and try again.')
		)
		.toBeVisible();
	expect(review.sharedWithStudent).toBe(false);
	expect(onclose).not.toHaveBeenCalled();

	await page.getByRole('button', { name: 'Cancel' }).click();
	review.title = 'Later edit';
	await review.save();
	expect(saveDocument).toHaveBeenCalledTimes(2);
	expect(saveDocument.mock.calls[1][0].document.sharedWithStudent).toBe(false);
});
