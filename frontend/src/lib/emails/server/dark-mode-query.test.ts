import { describe, expect, it } from 'vitest';
import { restoreDarkMode, restoreDarkModeQuery } from './dark-mode-query';

/** What Tailwind 4.3.3 produces once the library has copied the rule away from its parent at-rule. */
const flattened = `
	.dark_bg-_4b460d {
		background-color: rgb(75, 70, 13) !important;
	}
	.dark_text-neutral-100 {
		color: rgb(245, 245, 245) !important;
	}
`;

/** What Tailwind 4.3.2 produces, where the query survives the copy. */
const conditional = `
	@media (prefers-color-scheme: dark) {
		.dark_bg-_4b460d {
			background-color: rgb(75, 70, 13) !important;
		}
	}
`;

describe('restoreDarkModeQuery', () => {
	it('puts bare dark rules back behind a preference query', () => {
		const css = restoreDarkModeQuery(flattened);

		expect(css).toContain('@media (prefers-color-scheme: dark)');
		// Both rules move, and nothing is left applying unconditionally.
		expect(css.slice(0, css.indexOf('@media'))).not.toContain('.dark_');
		expect(css).toContain('.dark_bg-_4b460d');
		expect(css).toContain('.dark_text-neutral-100');
	});

	it('leaves a stylesheet that already scopes them untouched', () => {
		expect(restoreDarkModeQuery(conditional)).toBe(conditional);
	});

	it('keeps light rules unconditional', () => {
		const css = restoreDarkModeQuery(`.bg-white { background: #fff; }${flattened}`);

		expect(css.slice(0, css.indexOf('@media'))).toContain('.bg-white');
	});

	it('does nothing to a stylesheet with no dark rules', () => {
		expect(restoreDarkModeQuery('.a { color: red; }')).toBe('.a { color: red; }');
	});
});

describe('restoreDarkMode', () => {
	it('rewrites every style element and leaves the markup alone', () => {
		const html = restoreDarkMode(
			`<html><head><style>${flattened}</style></head><body><p class="dark_text-neutral-100">hi</p></body></html>`
		);

		expect(html).toContain('@media (prefers-color-scheme: dark)');
		expect(html).toContain('<p class="dark_text-neutral-100">hi</p>');
	});
});
