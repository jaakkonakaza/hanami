import {
	CodeBlock,
	FILE_KEY,
	SOURCE,
	codeLines,
	newAnnotation,
	render
} from './code-block-browser-test-support';
import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { estimateEditorHeight } from './codeblock-ssr-layout';

/**
 * Every shape the estimate models: the bare card, the staff banner, paragraph stacking, both
 * heading scales, and pre blocks short and tall. A tall pre is the case where a wrong per-line
 * constant compounds instead of hiding in the chrome.
 */
const FIXTURES: Array<{ html: string; staffOnly?: boolean }> = [
	{ html: '<p>Short comment</p>' },
	{ html: '<p>Short comment</p>', staffOnly: true },
	{ html: '<p>a</p><p>b</p><p>c</p>' },
	{ html: '<h1>Title</h1><p>Body</p>' },
	{ html: '<h2>Title</h2><p>Body</p>' },
	{ html: '<pre><code>a\nb</code></pre>' },
	{ html: '<pre><code>a\nb\nc\nd\ne\nf\ng\nh\ni\nj</code></pre>' },
	// Two, three and four rendered lines: the only fixtures that exercise the wrapped-line term.
	{ html: `<p>${'word '.repeat(20).trim()}</p>` },
	{ html: `<p>${'word '.repeat(40).trim()}</p>` },
	{ html: `<p>${'word '.repeat(60).trim()}</p>` }
];

test('the server estimate matches the rendered comment card', async () => {
	await page.viewport(1280, 900);
	for (const [index, fixture] of FIXTURES.entries()) {
		const annotationId = `Estimate${index.toString().padStart(4, '0')}`;
		const screen = await render(CodeBlock, {
			props: {
				lines: codeLines(SOURCE),
				fileKey: FILE_KEY,
				annotations: [
					newAnnotation(
						{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 4 },
						{ id: annotationId, contentHtml: fixture.html, staffOnly: fixture.staffOnly ?? false }
					)
				],
				onAnnotationContentChange: () => undefined
			}
		});

		// A card grows in three steps: placeholder, read-only fallback, then the lazily loaded
		// editor, which is what brings the staff-only notice. Waiting for that last step is
		// deterministic, where any fixed quiet interval is not: on a loaded machine an earlier
		// step can outlast the window and be measured as final. Keyed by this fixture's own
		// annotation so a card left from the previous iteration cannot be measured in its place.
		const rendered = await vi.waitFor(
			() => {
				const card = document.querySelector<HTMLElement>(
					`.editor-wrapper [data-annotation-id="${annotationId}"]`
				);
				expect(card).not.toBeNull();
				expect(card!.querySelector('.ProseMirror:not(.editor-fallback)')).not.toBeNull();
				const wrapper = card!.closest<HTMLElement>('.editor-wrapper')!;
				expect(wrapper.offsetHeight).toBeGreaterThan(20);
				return wrapper.offsetHeight;
			},
			{ timeout: 5000 }
		);

		const estimate = estimateEditorHeight(fixture.html, fixture.staffOnly ?? false);
		// Within a couple of pixels: close enough that code below a server-rendered comment cannot
		// visibly jump when the first measurement replaces the estimate.
		expect(
			Math.abs(rendered - estimate),
			`${fixture.html} real=${rendered} est=${estimate}`
		).toBeLessThanOrEqual(2);
		screen.unmount();
	}
});
