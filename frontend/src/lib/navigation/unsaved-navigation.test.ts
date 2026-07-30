import { describe, expect, it, vi } from 'vitest';
import { guardUnsavedNavigation, type NavigationSaveStatus } from './unsaved-navigation';

describe('guardUnsavedNavigation', () => {
	it.each<NavigationSaveStatus>(['unsaved', 'saving', 'error'])(
		'blocks an unload while persistence is %s',
		(status) => {
			const cancel = vi.fn();

			expect(guardUnsavedNavigation({ willUnload: true, cancel }, status)).toBe(true);
			expect(cancel).toHaveBeenCalledOnce();
		}
	);

	it.each<NavigationSaveStatus>(['idle', 'saved'])(
		'allows an unload while persistence is %s',
		(status) => {
			const cancel = vi.fn();

			expect(guardUnsavedNavigation({ willUnload: true, cancel }, status)).toBe(true);
			expect(cancel).not.toHaveBeenCalled();
		}
	);

	it('leaves in-app navigation to the owning feature', () => {
		const cancel = vi.fn();

		expect(guardUnsavedNavigation({ willUnload: false, cancel }, 'unsaved')).toBe(false);
		expect(cancel).not.toHaveBeenCalled();
	});
});
