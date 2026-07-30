import { annotationId, type Annotation } from '$lib/annotations/annotations';
import { scrollToElement } from '$lib/utils/scroll';

export type DeepLinkAnchor =
	| { kind: 'annotation'; id: string }
	| { kind: 'comment'; id: string }
	| { kind: 'file'; id: string };

/** Reads a location hash into a deep-link target, or null when it is not one. */
export function parseDeepLinkAnchor(hash: string): DeepLinkAnchor | null {
	const anchor = decodeURIComponent(hash.replace(/^#/, ''));
	if (anchor.startsWith('a-')) return { kind: 'annotation', id: anchor.slice(2) };
	if (anchor.startsWith('c-')) return { kind: 'comment', id: anchor.slice(2) };
	if (anchor.startsWith('f-')) return { kind: 'file', id: anchor.slice(2) };
	return null;
}

export function anchorElementId(anchor: DeepLinkAnchor): string {
	if (anchor.kind === 'file') return anchor.id;
	return `${anchor.kind === 'annotation' ? 'a' : 'c'}-${anchor.id}`;
}

/** fileKey of the block holding the annotation with this id, or undefined. */
export function annotationHostKey(
	fileAnnotations: Record<string, Annotation[]>,
	id: string
): string | undefined {
	return Object.entries(fileAnnotations).find(([, annotations]) =>
		annotations.some((annotation) => annotationId(annotation) === id)
	)?.[0];
}

/** Resolves once the anchor's element is in the DOM, polling because an
 *  annotation row only mounts after its file's code has loaded. Null if it
 *  never appears within the budget. */
export async function elementWhenReady(id: string, attempts = 40): Promise<HTMLElement | null> {
	for (let i = 0; i < attempts; i++) {
		const element = window.document.getElementById(id);
		if (element) return element;
		await new Promise((resolve) => setTimeout(resolve, 150));
	}
	return null;
}

export async function revealAnnotationComment(id: string): Promise<boolean> {
	const anchor = await elementWhenReady(`a-${id}`);
	if (!anchor) return false;
	const card = document.querySelector<HTMLElement>(`[data-annotation-id="${CSS.escape(id)}"]`);
	const target = card ?? anchor;
	scrollToElement(target, { offset: 6, onlyIfOffscreen: true });
	requestAnimationFrame(() => {
		card?.querySelector<HTMLElement>('[contenteditable="true"]')?.focus({ preventScroll: true });
	});
	return true;
}
