import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import GradingPanelsStoryHarness from './GradingPanelsStoryHarness.svelte';

test('blocks every publication action for a stale conflict', async () => {
	await render(GradingPanelsStoryHarness, {
		surface: 'finalize',
		variant: 'conflict'
	});

	await expect.element(page.getByRole('button', { name: 'Save draft' })).toBeDisabled();
	await expect.element(page.getByRole('button', { name: 'Mark ready' })).toBeDisabled();
	await expect.element(page.getByRole('button', { name: 'Send' })).toBeDisabled();
});

test('offers only sending while a prior publication is being reconciled', async () => {
	await render(GradingPanelsStoryHarness, {
		surface: 'finalize',
		variant: 'sending-conflict'
	});

	await expect.element(page.getByRole('button', { name: 'Save draft' })).toBeDisabled();
	await expect.element(page.getByRole('button', { name: 'Mark ready' })).toBeDisabled();
	await expect.element(page.getByRole('button', { name: 'Send' })).toBeEnabled();
});

test('keeps every action available on an editable assessment', async () => {
	await render(GradingPanelsStoryHarness, {
		surface: 'finalize',
		variant: 'default'
	});

	await expect.element(page.getByRole('button', { name: 'Save draft' })).toBeEnabled();
	await expect.element(page.getByRole('button', { name: 'Mark ready' })).toBeEnabled();
	await expect.element(page.getByRole('button', { name: 'Send' })).toBeEnabled();
});

test('explains why oversized rendered feedback cannot be marked ready', async () => {
	await render(GradingPanelsStoryHarness, {
		surface: 'finalize',
		variant: 'feedback-too-large'
	});

	await expect
		.element(page.getByRole('alert'))
		.toHaveTextContent('This assessment contains too much rendered feedback to send to A+.');
});
