import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import SubmissionQueueNavbarTools from './SubmissionQueueNavbarTools.svelte';

test('keeps direct actions available at intermediate navbar widths', async () => {
	await page.viewport(920, 600);
	const onAutoAssign = vi.fn();
	const onSendReady = vi.fn();
	await render(SubmissionQueueNavbarTools, {
		readyCount: 3,
		onAutoAssign,
		onSendReady
	});

	const autoAssign = page.getByRole('button', { name: 'Auto-assign' });
	const sendReady = page.getByRole('button', { name: 'Send 3 ready assessments to A+' });
	await expect.element(autoAssign).toBeVisible();
	await expect.element(sendReady).toBeVisible();
	expect(sendReady.element().querySelector('span[aria-hidden="true"]')?.textContent?.trim()).toBe(
		'3'
	);
	await autoAssign.hover();
	await expect.element(page.getByRole('tooltip')).toHaveTextContent('Auto-assign');
	await sendReady.hover();
	await expect
		.element(page.getByRole('tooltip'))
		.toHaveTextContent('Send 3 ready assessments to A+');
	await autoAssign.click();
	await sendReady.click();
	expect(onAutoAssign).toHaveBeenCalledOnce();
	expect(onSendReady).toHaveBeenCalledOnce();
	const compactMenu = document.querySelector<HTMLButtonElement>('[aria-label^="More actions"]');
	expect(compactMenu?.checkVisibility()).toBe(false);
});

test('uses the compact menu below the direct-action breakpoint', async () => {
	await page.viewport(800, 600);
	const onAutoAssign = vi.fn();
	await render(SubmissionQueueNavbarTools, {
		readyCount: 0,
		onAutoAssign,
		onSendReady: vi.fn()
	});

	const menu = page.getByRole('button', {
		name: 'More actions: Send 0 ready assessments to A+'
	});
	await expect.element(menu).toBeVisible();
	await menu.click();
	await page.getByRole('menuitem', { name: 'Auto-assign' }).click();
	expect(onAutoAssign).toHaveBeenCalledOnce();
});

test('renders a stable disabled pending control without action skeletons', async () => {
	await page.viewport(800, 600);
	await render(SubmissionQueueNavbarTools, { readyCount: null });

	const menu = page.getByRole('button', { name: 'More actions' });
	await expect.element(menu).toBeDisabled();
	expect(document.querySelector('[class*="animate-pulse"]')).toBeNull();
});

test('omits every mutating action for a viewer who may only read the queue', async () => {
	await page.viewport(920, 600);
	const onAutoAssign = vi.fn();
	const onSendReady = vi.fn();
	await render(SubmissionQueueNavbarTools, {
		readyCount: 3,
		onAutoAssign,
		onSendReady,
		readOnly: true
	});

	// Absent, not disabled: a disabled control reads as "not yet" when the truth is "not yours".
	expect(document.body.textContent).not.toContain('Auto-assign');
	expect(document.querySelectorAll('button')).toHaveLength(0);
	expect(onAutoAssign).not.toHaveBeenCalled();
	expect(onSendReady).not.toHaveBeenCalled();
});
