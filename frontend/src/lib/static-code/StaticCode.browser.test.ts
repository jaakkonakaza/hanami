import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import StaticCode from './StaticCode.svelte';
import type { StaticCodeBlock } from './model';

/** Three consecutive fully highlighted lines, so their backgrounds must form one unbroken block. */
const code: StaticCodeBlock = {
	lines: ['    checkpoint = seed + 8', '    ledger = [checkpoint]', '    total = 0'].map(
		(text, index) => ({
			line: index + 1,
			tokens: [{ text, color: '#393a34', colorDark: '#dbd7ca', highlighted: true }]
		})
	)
};

/** The painted background boxes of the highlighted runs, top to bottom. */
function highlightBoxes(): DOMRect[] {
	return [...document.querySelectorAll('[data-static-code] span')]
		.filter((span) => {
			const background = getComputedStyle(span).backgroundColor;
			return background !== 'transparent' && background !== 'rgba(0, 0, 0, 0)';
		})
		.map((span) => span.getBoundingClientRect())
		.sort((a, b) => a.top - b.top);
}

for (const colorScheme of ['light-dark', 'email'] as const) {
	for (const overflow of ['clip', 'wrap'] as const) {
		test(`highlighted rows leave no gap in ${colorScheme} ${overflow} mode`, async () => {
			await render(StaticCode, { props: { code, colorScheme, overflow } });

			const boxes = highlightBoxes();
			expect(boxes).toHaveLength(3);

			// A gap shows as an unhighlighted stripe between rows. Overlap is invisible, since the
			// highlight is opaque, so only the gap direction is an error.
			for (let i = 1; i < boxes.length; i += 1) {
				expect(boxes[i].top - boxes[i - 1].bottom).toBeLessThanOrEqual(0);
			}
		});
	}

	test(`the ${colorScheme} highlight covers the full row, not just the glyph box`, async () => {
		await render(StaticCode, { props: { code, colorScheme } });

		const rows = [...document.querySelectorAll('[data-static-code-line]')];
		const boxes = highlightBoxes();
		expect(rows).toHaveLength(3);

		for (const [index, box] of boxes.entries()) {
			expect(box.height).toBeGreaterThanOrEqual(rows[index].getBoundingClientRect().height);
		}
	});
}

test('a token that would vanish into its highlight is repainted', async () => {
	// vitesse-black punctuation on the note highlight measures a contrast of 1.0.
	await render(StaticCode, {
		props: {
			code: {
				lines: [
					{
						line: 1,
						tokens: [{ text: '(', color: '#999999', colorDark: '#444444', highlighted: true }]
					}
				]
			},
			colorScheme: 'light-dark',
			showLineNumbers: false,
			highlight: { light: '#fef9c3', dark: '#4b460d' }
		}
	});

	// Both theme values move only as far as needed to meet the contrast threshold.
	const token = document.querySelector<HTMLElement>('[data-static-code] span[data-t]')!;
	expect(getComputedStyle(token).color).toBe('rgb(113, 113, 113)');
	expect(document.querySelector('[data-static-code] style')!.textContent).toContain('#b2b2b2');
});

test('theme-aware excerpts follow the active code theme', async () => {
	const previous = document.documentElement.dataset.codeTheme;
	document.documentElement.dataset.codeTheme = 'github-light';
	try {
		await render(StaticCode, {
			props: {
				code: {
					lines: [
						{
							line: 1,
							tokens: [
								{
									text: 'value',
									color: '#111111',
									colorDark: '#eeeeee',
									colorGithubLight: '#123456',
									colorGithubDark: '#654321',
									colorCatppuccinLatte: '#abcdef',
									colorCatppuccinMocha: '#fedcba',
									highlighted: false
								}
							]
						}
					]
				},
				colorScheme: 'light-dark',
				themeAware: true,
				showLineNumbers: false
			}
		});

		const token = document.querySelector<HTMLElement>('[data-static-code] span[data-t]')!;
		expect(getComputedStyle(token).color).toBe('rgb(18, 52, 86)');
	} finally {
		if (previous === undefined) delete document.documentElement.dataset.codeTheme;
		else document.documentElement.dataset.codeTheme = previous;
	}
});
