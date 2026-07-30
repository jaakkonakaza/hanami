import {
	codePre,
	expectCodeVisible,
	expectCommentEditorFocused,
	expectEmailRequest,
	expectSavedAnnotations,
	mocks,
	openEmailDialog,
	pageData,
	renderReviewPage,
	sendEmailFromNavbar,
	tabUntil
} from './review-workspace-browser-test-support';
import { expect, test } from 'vitest';
import { page, userEvent } from 'vitest/browser';

test('creates two comments with the keyboard only and sends the email', async () => {
	await renderReviewPage(pageData());

	await tabUntil((el) => {
		const part = el?.getAttribute('data-part');
		return part === 'branch-control' || part === 'item';
	});
	await userEvent.keyboard('{ArrowRight}');
	await userEvent.keyboard('{ArrowDown}');
	await userEvent.keyboard('{ArrowRight}');
	await userEvent.keyboard('{ArrowDown}');
	await userEvent.keyboard('{Enter}');
	await expectCodeVisible();
	expect(mocks.getSubmissionFiles).toHaveBeenCalledWith(
		expect.objectContaining({ courseId: 7, exerciseId: 101, submissionId: 5001 })
	);

	// ArrowUp leaves the first code line, so set the caret directly before
	// selecting the line with the platform-independent Shift+ArrowDown path.
	await tabUntil((el) => el === codePre());
	window.getSelection()!.collapse(document.querySelector('.code-line[data-line="1"]')!, 0);
	await userEvent.keyboard('{Shift>}{ArrowDown}{/Shift}');
	await userEvent.keyboard('{Enter}');
	await expectCommentEditorFocused(1);
	await userEvent.keyboard('Nice function signature');

	await tabUntil((el) => el === codePre(), { shift: true });
	window.getSelection()!.collapse(document.querySelector('.code-line[data-line="3"]')!, 0);
	await userEvent.keyboard('{Shift>}{ArrowDown}{/Shift}');
	await userEvent.keyboard('{Enter}');
	await expectCommentEditorFocused(2);
	await userEvent.keyboard('Return early instead');

	await tabUntil(
		(el) => el?.tagName === 'BUTTON' && el.getAttribute('aria-label') === 'Email feedback',
		{ shift: true }
	);
	await userEvent.keyboard('{Enter}');
	await expect.element(page.getByTitle('Email preview')).toBeInTheDocument();
	const comments = [
		{ line: 1, comment: 'Nice function signature' },
		{ line: 3, comment: 'Return early instead' }
	];
	expectSavedAnnotations(comments, { fullLine: true });
	expectEmailRequest(mocks.previewFeedbackEmail, 101);

	await tabUntil(
		(el) => el?.tagName === 'BUTTON' && (el.textContent?.includes('Send email') ?? false)
	);
	await userEvent.keyboard('{Enter}');
	await expect
		.element(page.getByText('Sent to student@example.com, staff@example.com'))
		.toBeInTheDocument();
	expectEmailRequest(mocks.sendFeedbackEmail, 101);
}, 30_000);

test('creates two comments with the mouse and sends the email', async () => {
	await renderReviewPage(pageData());

	await page.getByText('Kierros 1').click();
	await page.getByText('exercise1').click();
	await page.getByText('hello.py').click();
	await expectCodeVisible();

	await page.getByText('def greet(name):').dblClick();
	await expectCommentEditorFocused(1);
	await page.getByRole('textbox', { name: 'Write a comment…' }).fill('Descriptive name');

	await page.getByText('return message').dblClick();
	await expectCommentEditorFocused(2);
	await page
		.getByRole('textbox', { name: 'Write a comment…' })
		.last()
		.fill('Consider inlining this');

	await page.getByRole('button', { name: 'Email feedback' }).click();
	await expect.element(page.getByTitle('Email preview')).toBeInTheDocument();
	expect(page.getByTitle('Email preview').element()).toHaveClass('border-0');
	const comments = [
		{ line: 1, comment: 'Descriptive name' },
		{ line: 3, comment: 'Consider inlining this' }
	];
	expectSavedAnnotations(comments);
	expectEmailRequest(mocks.previewFeedbackEmail, 101);

	await page.getByRole('button', { name: 'Send email' }).click();
	await expect
		.element(page.getByText('Sent to student@example.com, staff@example.com'))
		.toBeInTheDocument();
	expectEmailRequest(mocks.sendFeedbackEmail, 101);
	expect(mocks.saveStudentDocument.mock.calls[0]?.[0].expectedUpdatedAtMillis).toBe(100);
	expect(mocks.saveStudentDocument).toHaveBeenCalledOnce();
});

test('shows email preview rendering failures', async () => {
	mocks.previewFeedbackEmail.mockRejectedValue(new Error('render failed'));
	await renderReviewPage(pageData());

	await page.getByRole('button', { name: 'Email feedback' }).click();
	await expect
		.element(page.getByRole('alert'))
		.toHaveTextContent('The email preview could not be rendered: render failed');
	expect(page.getByRole('button', { name: 'Send email' }).element()).toBeDisabled();
});

test('does not render or send after the preflight save finds a revision conflict', async () => {
	mocks.saveStudentDocument.mockResolvedValueOnce({
		success: false,
		conflict: true
	});
	await openEmailDialog();

	await expect
		.element(page.getByRole('button', { name: 'Load latest version' }))
		.toBeInTheDocument();
	expect(page.getByRole('button', { name: 'Send email' }).element()).toBeDisabled();
	expect(mocks.previewFeedbackEmail).not.toHaveBeenCalled();
	expect(mocks.sendFeedbackEmail).not.toHaveBeenCalled();
});

test('shows the files that blocked the email instead of sending a partial one', async () => {
	mocks.previewFeedbackEmail.mockResolvedValue({
		status: 'unavailable',
		failures: [{ key: '1/exercise1/hello.py@101:5001', reason: 'load-failed' }]
	});
	await openEmailDialog();

	await expect.element(page.getByRole('alert')).toHaveTextContent('1/exercise1/hello.py@101:5001');
	expect(page.getByRole('button', { name: 'Send email' }).element()).toBeDisabled();
	expect(mocks.sendFeedbackEmail).not.toHaveBeenCalled();
});

test('requires reload when the stored revision moved ahead of the preview', async () => {
	mocks.previewFeedbackEmail.mockResolvedValue({ status: 'conflict' });
	await openEmailDialog();

	await expect
		.element(page.getByRole('button', { name: 'Load latest version' }))
		.toBeInTheDocument();
	expect(mocks.sendFeedbackEmail).not.toHaveBeenCalled();
});

test('requires reload when the document changes while the email is sending', async () => {
	mocks.sendFeedbackEmail.mockResolvedValue({
		status: 'conflict'
	});
	mocks.saveStudentDocument.mockResolvedValueOnce({
		success: true,
		documentId: 1,
		updatedAtMillis: 101
	});
	await sendEmailFromNavbar();

	await expect
		.element(page.getByRole('button', { name: 'Load latest version' }))
		.toBeInTheDocument();
	expect(mocks.sendFeedbackEmail).toHaveBeenCalledTimes(1);
	expect(mocks.saveStudentDocument).toHaveBeenCalledOnce();
});
