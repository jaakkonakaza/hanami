import { afterEach, expect, test, vi } from 'vitest';
import type { Block } from '$lib/documents/schema';
import { ReviewWorkspaceViewport } from './review-workspace-viewport.svelte';

const ref = (exerciseId: number) => ({
	weekId: 1,
	module: 'pack',
	filename: 'functions.py',
	exerciseId,
	submissionId: exerciseId * 100
});

const blocks: Block[] = [
	{ type: 'file', id: 'fileaaaaaaa1', ref: ref(9) },
	{ type: 'comment', id: 'commentaaaa1', content: '<p>Overall feedback</p>' },
	{ type: 'file', id: 'fileaaaaaaa2', ref: ref(10) }
];

/** The geometry every case reads against: a 400px region with a tall middle comment. */
function mountBlocks(): { region: HTMLElement; stop: () => void } {
	const region = document.createElement('div');
	region.dataset.scrollRegion = '';
	region.style.cssText = 'height: 400px; overflow-y: auto';
	for (const [index, block] of blocks.entries()) {
		const card = document.createElement('div');
		card.dataset.blockId = block.id;
		card.style.height = index === 1 ? '600px' : '300px';
		const anchor = document.createElement('span');
		anchor.dataset.reviewScrollAnchor = '';
		anchor.style.cssText = 'display: block; height: 0';
		card.append(anchor);
		region.append(card);
	}
	document.body.append(region);
	return { region, stop: () => region.remove() };
}

let cleanup: Array<() => void> = [];
afterEach(() => {
	for (const stop of cleanup) stop();
	cleanup = [];
});

test('before the scroll tracker reports, the selection is seeded from the first block', () => {
	const viewport = new ReviewWorkspaceViewport(() => blocks);

	expect(viewport.activeBlockId).toBe('fileaaaaaaa1');
	expect(viewport.activeFileBlockId).toBe('fileaaaaaaa1');
});

test('a middle comment clears the file selection instead of jumping to the first file', async () => {
	const viewport = new ReviewWorkspaceViewport(() => blocks);
	const { region, stop } = mountBlocks();
	cleanup.push(stop);
	cleanup.push(viewport.observe(blocks.map((block) => block.id)));

	await vi.waitFor(() => expect(viewport.visibleFileBlockId).toBe('fileaaaaaaa1'));

	region.scrollTop = 350;
	region.dispatchEvent(new Event('scroll'));
	await vi.waitFor(() => expect(viewport.activeBlockId).toBe('commentaaaa1'));

	// The regression this guards: with no file in view the tree must not snap to the first file.
	expect(viewport.activeFileBlockId).toBeNull();
});

test('scrolling on to the next file moves the selection forward', async () => {
	const viewport = new ReviewWorkspaceViewport(() => blocks);
	const { region, stop } = mountBlocks();
	cleanup.push(stop);
	cleanup.push(viewport.observe(blocks.map((block) => block.id)));

	await vi.waitFor(() => expect(viewport.visibleFileBlockId).toBe('fileaaaaaaa1'));

	region.scrollTop = 800;
	region.dispatchEvent(new Event('scroll'));
	await vi.waitFor(() => expect(viewport.activeFileBlockId).toBe('fileaaaaaaa2'));
});
