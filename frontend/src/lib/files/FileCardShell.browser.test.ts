import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import FileCardShellTestHost from './file-card-shell-test-host.svelte';

test('keeps an opaque gap above the rounded header while file contents scroll underneath', async () => {
	await render(FileCardShellTestHost);

	const scrollRegion = page.getByTestId('file-card-scroll-region').element();
	const heading = page.getByRole('heading', { name: 'src/parser.py' }).element();
	const card = heading.closest('section');
	const header = heading.closest('.sticky');
	const spacer = header?.querySelector<HTMLElement>('[data-file-card-header-spacer]');
	const headerBody = header?.querySelector<HTMLElement>('[data-file-card-header-body]');
	const content = card?.querySelector<HTMLElement>('[data-file-card-content]');

	expect(card).not.toBeNull();
	expect(header).not.toBeNull();
	expect(spacer).not.toBeNull();
	expect(headerBody).not.toBeNull();
	expect(content).not.toBeNull();
	expect(getComputedStyle(card!).overflow).toBe('visible');
	expect(getComputedStyle(card!).borderLeftWidth).toBe('0px');
	expect(getComputedStyle(header!).backgroundColor).not.toBe('rgba(0, 0, 0, 0)');
	expect(getComputedStyle(header!).pointerEvents).toBe('none');
	expect(getComputedStyle(headerBody!).pointerEvents).toBe('auto');
	expect(getComputedStyle(headerBody!).borderTopLeftRadius).not.toBe('0px');
	expect(getComputedStyle(headerBody!).borderTopWidth).not.toBe('0px');
	expect(getComputedStyle(content!).borderLeftWidth).not.toBe('0px');
	expect(headerBody!.classList).toContain('border-primary-400-600');
	expect(content!.classList).toContain('border-primary-400-600');
	expect(getComputedStyle(headerBody!).borderTopColor).toBe(
		getComputedStyle(content!).borderLeftColor
	);
	expect(getComputedStyle(spacer!).backgroundColor).not.toBe('rgba(0, 0, 0, 0)');
	const restingCardRect = card!.getBoundingClientRect();
	const restingSpacerRect = spacer!.getBoundingClientRect();
	const restingHeaderBodyRect = headerBody!.getBoundingClientRect();
	expect(restingSpacerRect.height).toBeGreaterThan(0);
	expect(restingSpacerRect.bottom).toBeCloseTo(restingCardRect.top, 0);
	expect(restingHeaderBodyRect.top).toBeCloseTo(restingCardRect.top, 0);

	scrollRegion.scrollTop = (card as HTMLElement).offsetTop + 80;

	await expect
		.poll(() => header!.getBoundingClientRect().top)
		.toBeCloseTo(scrollRegion.getBoundingClientRect().top, 0);
	const spacerRect = spacer!.getBoundingClientRect();
	const stickyHeaderBodyRect = headerBody!.getBoundingClientRect();
	expect(stickyHeaderBodyRect.top).toBeCloseTo(spacerRect.bottom, 0);
	expect(stickyHeaderBodyRect.top).toBeGreaterThan(scrollRegion.getBoundingClientRect().top);
	expect(getComputedStyle(spacer!).pointerEvents).toBe('none');

	scrollRegion.scrollTop = scrollRegion.scrollHeight;

	await expect
		.poll(() => header!.getBoundingClientRect().bottom)
		.toBeCloseTo(card!.getBoundingClientRect().bottom, 0);
});
