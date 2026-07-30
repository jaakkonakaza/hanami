import { expect, vi } from 'vitest';

export function selectTextWithPointer(
	startNode: Node,
	startOffset: number,
	endNode: Node,
	endOffset: number,
	pointerTarget: Element,
	releaseTarget: EventTarget = document
): void {
	pointerTarget.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
	const selection = window.getSelection();
	if (!selection) throw new Error('Expected the browser selection API');
	selection.setBaseAndExtent(startNode, startOffset, endNode, endOffset);
	releaseTarget.dispatchEvent(new MouseEvent('mouseup', { bubbles: true }));
}

export function selectElementTextWithPointer(element: Element): void {
	const text = element.firstChild;
	if (!text) throw new Error('Expected the selected element to have a text node');
	selectTextWithPointer(text, 0, text, text.textContent?.length ?? 0, element);
}

export async function waitForActiveElementWithin(selector: string): Promise<HTMLElement> {
	let active: HTMLElement | null = null;
	await vi.waitFor(
		() => {
			active = document.activeElement?.closest<HTMLElement>(selector) ?? null;
			expect(active).not.toBeNull();
		},
		{ timeout: 5_000 }
	);
	return active!;
}
