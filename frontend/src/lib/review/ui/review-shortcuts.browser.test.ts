import { describe, expect, it, vi } from 'vitest';
import { handleReviewShortcut } from './review-shortcuts';

function operations(isMac = true) {
	return {
		isMac,
		save: vi.fn(),
		toggleStudentSwitcher: vi.fn(),
		toggleQuickOpen: vi.fn(),
		editSarif: vi.fn(),
		undo: vi.fn(),
		redo: vi.fn(),
		showHelp: vi.fn(),
		focusFilter: vi.fn()
	};
}

describe('review shortcuts', () => {
	it('routes primary undo and Windows redo to the shared history', () => {
		const handlers = operations(false);
		const undo = new KeyboardEvent('keydown', { key: 'z', ctrlKey: true, cancelable: true });
		handleReviewShortcut(undo, handlers);
		const redo = new KeyboardEvent('keydown', { key: 'y', ctrlKey: true, cancelable: true });
		handleReviewShortcut(redo, handlers);

		expect(undo.defaultPrevented).toBe(true);
		expect(redo.defaultPrevented).toBe(true);
		expect(handlers.undo).toHaveBeenCalledOnce();
		expect(handlers.redo).toHaveBeenCalledOnce();
	});

	it('leaves native input history and composition untouched', () => {
		const handlers = operations();
		const input = document.createElement('input');
		const inputUndo = new KeyboardEvent('keydown', { key: 'z', metaKey: true, bubbles: true });
		input.addEventListener('keydown', (event) => handleReviewShortcut(event, handlers));
		input.dispatchEvent(inputUndo);
		const composingUndo = new KeyboardEvent('keydown', {
			key: 'z',
			metaKey: true,
			isComposing: true
		});
		handleReviewShortcut(composingUndo, handlers);

		expect(handlers.undo).not.toHaveBeenCalled();
		expect(inputUndo.defaultPrevented).toBe(false);
		expect(composingUndo.defaultPrevented).toBe(false);
	});

	it('does not trigger unmodified workspace keys from editable content', () => {
		const handlers = operations();
		const editor = document.createElement('div');
		editor.contentEditable = 'true';
		editor.addEventListener('keydown', (event) => handleReviewShortcut(event, handlers));
		editor.dispatchEvent(new KeyboardEvent('keydown', { key: '/', bubbles: true }));

		expect(handlers.focusFilter).not.toHaveBeenCalled();
	});

	it('opens the SARIF editor with the documented global chord', () => {
		const handlers = operations();
		const event = new KeyboardEvent('keydown', {
			key: 's',
			metaKey: true,
			shiftKey: true,
			cancelable: true
		});

		handleReviewShortcut(event, handlers);

		expect(event.defaultPrevented).toBe(true);
		expect(handlers.editSarif).toHaveBeenCalledOnce();
		expect(handlers.save).not.toHaveBeenCalled();
	});
});
