import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';

let finishLanguageLoad: (() => void) | undefined;

vi.mock('$lib/utils/lowlight', async (importOriginal) => ({
	...(await importOriginal<typeof import('$lib/utils/lowlight')>()),
	loadLowlightLanguages: vi.fn(
		() =>
			new Promise<void>((resolve) => {
				finishLanguageLoad = resolve;
			})
	)
}));

import Editor from './Editor.svelte';

test('keeps the server-shaped editor visible until language setup finishes', async () => {
	await render(Editor, {
		props: {
			annotation: {
				id: 'pending-language',
				content: '<h3>Visible while loading</h3><p>Stable comment body</p>'
			},
			registerEditor: vi.fn(),
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	const fallback = document.querySelector<HTMLElement>('.editor-fallback');
	expect(fallback?.textContent).toContain('Visible while loading');
	const fallbackHeight = fallback?.getBoundingClientRect().height;
	const fallbackHeading = fallback!.querySelector<HTMLElement>('h3')!;
	const fallbackParagraph = fallback!.querySelector<HTMLElement>('p')!;
	expect(getComputedStyle(fallbackHeading).marginTop).toBe('0px');
	expect(getComputedStyle(fallbackParagraph).marginBottom).toBe('0px');
	const fallbackRect = fallback!.getBoundingClientRect();
	const fallbackHeadingRect = fallbackHeading.getBoundingClientRect();
	const fallbackParagraphRect = fallbackParagraph.getBoundingClientRect();
	expect(fallbackHeadingRect.left - fallbackRect.left).toBeCloseTo(
		Number.parseFloat(getComputedStyle(fallback!).paddingLeft),
		1
	);
	expect(fallbackHeadingRect.left).toBeCloseTo(fallbackParagraphRect.left, 1);
	expect(fallbackHeadingRect.width).toBeCloseTo(fallbackParagraphRect.width, 1);

	finishLanguageLoad?.();
	await vi.waitFor(() => expect(document.querySelector('.editor-fallback')).toBeNull());
	const hydrated = document.querySelector<HTMLElement>(
		'#annotation-editor-pending-language > .tiptap'
	);
	expect(hydrated?.textContent).toContain('Visible while loading');
	expect(hydrated?.getBoundingClientRect().height).toBeCloseTo(fallbackHeight!, 1);
	expect(hydrated?.querySelector('h3')?.getBoundingClientRect().left).toBeCloseTo(
		fallbackHeadingRect.left,
		1
	);
});

test('keeps code block geometry stable while language setup finishes', async () => {
	await render(Editor, {
		props: {
			annotation: {
				id: 'pending-code-language',
				content:
					'<pre><code class="language-python">def greet(name):\n    return f"Hello {name}"</code></pre>'
			},
			registerEditor: vi.fn(),
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	const fallbackCode = document.querySelector<HTMLElement>('.editor-fallback pre')!;
	const fallbackRect = fallbackCode.getBoundingClientRect();
	const fallbackStyle = getComputedStyle(fallbackCode);
	const fallbackPadding = [
		fallbackStyle.paddingTop,
		fallbackStyle.paddingRight,
		fallbackStyle.paddingBottom,
		fallbackStyle.paddingLeft
	];

	finishLanguageLoad?.();
	await vi.waitFor(() => expect(document.querySelector('.editor-fallback')).toBeNull());
	const hydratedCode = document.querySelector<HTMLElement>(
		'#annotation-editor-pending-code-language pre'
	)!;
	const hydratedRect = hydratedCode.getBoundingClientRect();
	const hydratedStyle = getComputedStyle(hydratedCode);

	expect([
		hydratedStyle.paddingTop,
		hydratedStyle.paddingRight,
		hydratedStyle.paddingBottom,
		hydratedStyle.paddingLeft
	]).toEqual(fallbackPadding);
	expect(hydratedRect.height).toBeCloseTo(fallbackRect.height, 1);
	expect(hydratedRect.width).toBeCloseTo(fallbackRect.width, 1);
});
