import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import AplusFeedbackDialog from './AplusFeedbackDialog.svelte';

test('shows A+ feedback without offering annotation controls', async () => {
	await render(AplusFeedbackDialog, {
		props: {
			filename: 'main.py',
			feedback: '<p>Automatic feedback</p>',
			href: 'https://plus.example.test/submissions/42',
			onclose: vi.fn()
		}
	});

	const frame = page.getByTitle('Preview A+ feedback for main.py');
	await expect
		.element(frame)
		.toHaveAttribute('sandbox', 'allow-popups allow-popups-to-escape-sandbox');
	expect(frame.element()).toHaveAttribute('srcdoc', expect.stringContaining("script-src 'none'"));
	await expect.element(page.getByText('Create comment from selection')).not.toBeInTheDocument();
	await expect
		.element(page.getByRole('link', { name: 'Open assignment in A+' }))
		.toHaveAttribute('href', 'https://plus.example.test/submissions/42');
});
