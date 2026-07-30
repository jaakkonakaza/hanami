import { describe, expect, test, vi } from 'vitest';
import {
	formatShortcut,
	handleDialogDefaultAction,
	handleShortcut,
	hasOpenDialog,
	shortcuts
} from './keyboard-shortcuts';

function key(overrides: Partial<Parameters<typeof handleShortcut>[0]> = {}) {
	return {
		key: 's',
		metaKey: false,
		ctrlKey: false,
		altKey: false,
		shiftKey: false,
		repeat: false,
		isComposing: false,
		preventDefault: vi.fn(),
		...overrides
	};
}

describe('formatShortcut', () => {
	test.each([
		[true, '⌘K'],
		[false, '^K']
	])('formats the primary modifier for isMac=%s', (isMac, expected) => {
		expect(formatShortcut(shortcuts.switchStudent, isMac)).toBe(expected);
	});

	test.each([
		[true, '⌥↑'],
		[false, 'Alt↑']
	])('formats the alternate modifier for isMac=%s', (isMac, expected) => {
		expect(formatShortcut(shortcuts.moveUp, isMac)).toBe(expected);
	});

	test('normalizes named keys and compact modifier chords', () => {
		expect(formatShortcut(shortcuts.confirm, true)).toBe('⏎');
		expect(formatShortcut(shortcuts.cancel, true)).toBe('Esc');
		expect(formatShortcut(shortcuts.redo, true)).toBe('⇧⌘Z');
		expect(formatShortcut(shortcuts.openSettings, true)).toBe('⌘.');
	});
});

describe('handleDialogDefaultAction', () => {
	test('invokes the default action for an unmodified Enter press', () => {
		const event = {
			...key({ key: 'Enter' }),
			defaultPrevented: false,
			target: null
		};
		const action = vi.fn();

		expect(handleDialogDefaultAction(event, action)).toBe(true);
		expect(event.preventDefault).toHaveBeenCalledOnce();
		expect(action).toHaveBeenCalledOnce();
	});

	test.each([{ repeat: true }, { isComposing: true }, { shiftKey: true }])(
		'ignores unsafe Enter variants: $repeat/$isComposing/$shiftKey',
		(overrides) => {
			const event = {
				...key({ key: 'Enter', ...overrides }),
				defaultPrevented: false,
				target: null
			};
			const action = vi.fn();

			expect(handleDialogDefaultAction(event, action)).toBe(false);
			expect(event.preventDefault).not.toHaveBeenCalled();
			expect(action).not.toHaveBeenCalled();
		}
	);
});

describe('handleShortcut', () => {
	test.each([{ metaKey: true }, { ctrlKey: true }])(
		'handles the shortcut for $metaKey/$ctrlKey',
		(modifier) => {
			const event = key(modifier);
			const action = vi.fn();

			expect(handleShortcut(event, shortcuts.save, action)).toBe(true);
			expect(event.preventDefault).toHaveBeenCalledOnce();
			expect(action).toHaveBeenCalledOnce();
		}
	);

	test('matches keys case-insensitively', () => {
		const event = key({ key: 'K', metaKey: true });
		const action = vi.fn();

		expect(handleShortcut(event, shortcuts.switchStudent, action)).toBe(true);
		expect(event.preventDefault).toHaveBeenCalledOnce();
		expect(action).toHaveBeenCalledOnce();
	});

	test.each([{ repeat: true }, { isComposing: true }])(
		'consumes $repeat/$isComposing events without invoking the action',
		(overrides) => {
			const event = key({ ctrlKey: true, ...overrides });
			const action = vi.fn();

			expect(handleShortcut(event, shortcuts.save, action)).toBe(true);
			expect(event.preventDefault).toHaveBeenCalledOnce();
			expect(action).not.toHaveBeenCalled();
		}
	);

	test.each([
		{},
		{ key: 'x', ctrlKey: true },
		{ ctrlKey: true, shiftKey: true },
		{ metaKey: true, altKey: true }
	])('leaves unrelated shortcuts alone', (overrides) => {
		const event = key(overrides);
		const action = vi.fn();

		expect(handleShortcut(event, shortcuts.save, action)).toBe(false);
		expect(event.preventDefault).not.toHaveBeenCalled();
		expect(action).not.toHaveBeenCalled();
	});

	test('matches alternate shortcuts exactly', () => {
		const event = key({ key: 'ArrowUp', altKey: true });
		const action = vi.fn();

		expect(handleShortcut(event, shortcuts.moveUp, action)).toBe(true);
		expect(event.preventDefault).toHaveBeenCalledOnce();
		expect(action).toHaveBeenCalledOnce();
	});
});

describe('hasOpenDialog', () => {
	test('ignores hidden portalled dialogs', () => {
		const querySelector = vi.fn(() => null);

		expect(hasOpenDialog({ querySelector })).toBe(false);
		expect(querySelector).toHaveBeenCalledWith('[role="dialog"]:not([hidden])');
	});
});
