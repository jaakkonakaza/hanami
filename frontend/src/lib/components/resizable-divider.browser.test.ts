import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import ResizableDividerTestHarness from './ResizableDividerTestHarness.svelte';

test('cleans up and persists after pointer capture is lost', async () => {
	const onPersist = vi.fn();
	const rendered = await render(ResizableDividerTestHarness, { props: { onPersist } });
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;
	separator.setPointerCapture = vi.fn();
	separator.hasPointerCapture = vi.fn(() => true);
	separator.releasePointerCapture = vi.fn();

	separator.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, pointerId: 3 }));
	expect(document.body.classList.contains('select-none')).toBe(true);
	separator.dispatchEvent(new PointerEvent('lostpointercapture', { bubbles: true, pointerId: 3 }));

	expect(document.body.classList.contains('select-none')).toBe(false);
	expect(onPersist).toHaveBeenCalledOnce();
	await rendered.unmount();
});

test('cleans up an active drag when the divider is destroyed', async () => {
	const rendered = await render(ResizableDividerTestHarness);
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;
	separator.setPointerCapture = vi.fn();
	separator.hasPointerCapture = vi.fn(() => true);
	separator.releasePointerCapture = vi.fn();
	separator.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, pointerId: 4 }));

	await rendered.unmount();

	expect(document.body.classList.contains('select-none')).toBe(false);
});
