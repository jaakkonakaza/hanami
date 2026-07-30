import { describe, expect, it, vi } from 'vitest';
import { AnnotationEditorFocus } from './annotation-editor-focus';

type FocusCommand = (position: 'start' | 'end', options: { scrollIntoView: false }) => unknown;

function mockFocus() {
	return vi.fn<FocusCommand>();
}

function editor(focus: FocusCommand) {
	return {
		isEmpty: false,
		commands: {
			focus(position: 'start' | 'end', options: { scrollIntoView: false }) {
				return focus(position, options);
			}
		}
	};
}

describe('AnnotationEditorFocus', () => {
	it('focuses when the requested lazy editor registers', () => {
		const focus = mockFocus();
		const coordinator = new AnnotationEditorFocus((id) => id === 'a');

		coordinator.focus('a');
		expect(focus).not.toHaveBeenCalled();
		coordinator.register('a', () => editor(focus));

		expect(focus).toHaveBeenCalledWith('end', { scrollIntoView: false });
	});

	it('only focuses the latest pending request', () => {
		const first = mockFocus();
		const second = mockFocus();
		const coordinator = new AnnotationEditorFocus(() => true);

		coordinator.focus('a');
		coordinator.focus('b');
		coordinator.register('a', () => editor(first));
		coordinator.register('b', () => editor(second));

		expect(first).not.toHaveBeenCalled();
		expect(second).toHaveBeenCalledOnce();
	});

	it('forgets removed editors and pending requests', () => {
		const focus = mockFocus();
		const coordinator = new AnnotationEditorFocus(() => true);
		coordinator.focus('a');
		coordinator.forget('a');
		coordinator.register('a', () => editor(focus));
		expect(focus).not.toHaveBeenCalled();

		coordinator.dispose();
		expect(coordinator.editor('a')).toBeNull();
	});

	it('keeps a pending request across editor lifecycle registration', () => {
		const focus = mockFocus();
		const coordinator = new AnnotationEditorFocus(() => true);
		coordinator.focus('a');
		coordinator.register('a', null);
		coordinator.register('a', () => editor(focus));
		expect(focus).toHaveBeenCalledOnce();
	});

	it('preserves the requested caret boundary until a lazy editor registers', () => {
		const focus = mockFocus();
		const coordinator = new AnnotationEditorFocus(() => true);

		coordinator.focus('a', 'start');
		coordinator.register('a', () => editor(focus));

		expect(focus).toHaveBeenCalledWith('start', { scrollIntoView: false });
	});
});
