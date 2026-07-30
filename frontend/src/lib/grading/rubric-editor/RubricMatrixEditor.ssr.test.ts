import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import { m } from '$lib/paraglide/messages';
import RubricMatrixEditorTestHarness from './RubricMatrixEditorTestHarness.svelte';

describe('RubricMatrixEditor SSR', () => {
	it('renders the stacked cards for a narrow hint', () => {
		const { body } = render(RubricMatrixEditorTestHarness, {
			props: { viewportHint: 'narrow' }
		});

		expect(body).not.toContain('<table');
		expect(body).toContain(`>${m.rubrics_matrix_levels()}</h3>`);
	});

	it('renders the grid for a wide hint', () => {
		const { body } = render(RubricMatrixEditorTestHarness, {
			props: { viewportHint: 'wide' }
		});

		expect(body).toContain('<table');
		expect(body).toContain('scope="row"');
	});

	it('keeps the medium hint below this editor’s wide grid breakpoint', () => {
		const { body } = render(RubricMatrixEditorTestHarness, {
			props: { viewportHint: 'medium' }
		});

		expect(body).not.toContain('<table');
		expect(body).toContain(`>${m.rubrics_matrix_levels()}</h3>`);
	});

	it('encodes every structure-changing viewport breakpoint before hydration', () => {
		const appHtml = readFileSync(resolve(import.meta.dirname, '../../../app.html'), 'utf8');

		expect(appHtml).toContain(
			"innerWidth >= 1024 ? 'wide' : innerWidth >= 768 ? 'medium' : 'narrow'"
		);
		expect(
			readFileSync(resolve(import.meta.dirname, 'RubricMatrixEditor.svelte'), 'utf8')
		).toContain('{#if viewport.wide}');
	});
});
