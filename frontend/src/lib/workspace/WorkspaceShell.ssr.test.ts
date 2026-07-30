import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import WorkspaceShellTestHarness from './WorkspaceShellTestHarness.svelte';

describe('WorkspaceShell SSR', () => {
	it('renders one stable panel tree with sized panels hidden on mobile', () => {
		const { body } = render(WorkspaceShellTestHarness, {
			props: { mobile: true, rail: true }
		});

		expect(body).toContain('id="test-files"');
		expect(body).toContain('id="test-content"');
		expect(body).toContain('id="test-comments"');
		expect(body.match(/max-md:hidden/g)).toHaveLength(2);
		expect(body).toContain('data-testid="mobile-workspace"');
	});
});
