import { describe, expect, test } from 'vitest';
import { render } from 'svelte/server';
import KbdTestHost from './kbd-test-host.svelte';
import { shortcuts } from '$lib/utils/keyboard-shortcuts';

describe('Kbd SSR', () => {
	test.each([
		[true, shortcuts.switchStudent, '⌘K'],
		[false, shortcuts.switchStudent, '^K'],
		[true, shortcuts.moveUp, '⌥↑'],
		[false, shortcuts.moveUp, 'Alt↑']
	])('renders the server-provided platform for isMac=%s', (isMac, shortcut, expected) => {
		const html = render(KbdTestHost, { props: { isMac, shortcut } }).body;

		expect(html).toContain(expected);
		expect(html).not.toContain(isMac ? 'Alt' : '⌥');
	});
});
