import { afterEach, describe, expect, test, vi } from 'vitest';
import {
	ManualSave,
	type ManualSaveNavigation,
	type ManualSaveOptions
} from './manual-save.svelte';

function setup(overrides: Partial<ManualSaveOptions> = {}) {
	let dirty = true;
	let changeKey = 'initial';
	let guard: ((navigation: ManualSaveNavigation) => void) | undefined;
	const options: ManualSaveOptions = {
		isDirty: () => dirty,
		changeKey: () => changeKey,
		save: vi.fn(async () => true),
		discard: vi.fn(),
		unsavedMessage: () => 'unsaved changes',
		...overrides
	};
	const manualSave = new ManualSave(options, (callback) => (guard = callback));
	const navigate = (willUnload = false) => {
		const cancel = vi.fn();
		guard!({ willUnload, cancel });
		return cancel;
	};
	return {
		manualSave,
		options,
		navigate,
		setDirty: (value: boolean) => (dirty = value),
		setChangeKey: (value: string) => (changeKey = value)
	};
}

afterEach(() => {
	vi.unstubAllGlobals();
});

describe('ManualSave.save', () => {
	test('success transitions idle -> saving -> saved and returns true', async () => {
		let resolve!: (value: boolean) => void;
		const { manualSave, setDirty } = setup({ save: () => new Promise((r) => (resolve = r)) });
		expect(manualSave.status).toBe('idle');

		const pending = manualSave.save();
		expect(manualSave.status).toBe('saving');
		expect(manualSave.saving).toBe(true);

		setDirty(false);
		resolve(true);
		await expect(pending).resolves.toBe(true);
		expect(manualSave.status).toBe('saved');
	});

	test('a save that reports failure yields error and returns false', async () => {
		const { manualSave } = setup({ save: async () => false });
		await expect(manualSave.save()).resolves.toBe(false);
		expect(manualSave.status).toBe('error');
	});

	test('a throwing save yields error and returns false without rethrowing', async () => {
		const { manualSave } = setup({
			save: async () => {
				throw new Error('boom');
			}
		});
		await expect(manualSave.save()).resolves.toBe(false);
		expect(manualSave.status).toBe('error');
	});

	test('does nothing when clean', async () => {
		const { manualSave, options, setDirty } = setup();
		setDirty(false);
		await expect(manualSave.save()).resolves.toBe(false);
		expect(options.save).not.toHaveBeenCalled();
		expect(manualSave.status).toBe('idle');
	});

	test('a second call while saving is a no-op', async () => {
		let resolve!: (value: boolean) => void;
		const save = vi.fn(() => new Promise<boolean>((r) => (resolve = r)));
		const { manualSave } = setup({ save });

		const first = manualSave.save();
		await expect(manualSave.save()).resolves.toBe(false);
		expect(save).toHaveBeenCalledTimes(1);

		resolve(true);
		await expect(first).resolves.toBe(true);
	});

	test('a new edit clears a stale error status', async () => {
		const { manualSave, setChangeKey } = setup({ save: async () => false });
		await manualSave.save();
		expect(manualSave.status).toBe('error');

		setChangeKey('corrected');
		manualSave.syncChange('corrected');
		expect(manualSave.status).toBe('idle');
	});

	test('an edit made during a save clears the saved status once the request settles', async () => {
		let resolve!: (value: boolean) => void;
		const { manualSave, setChangeKey, setDirty } = setup({
			save: () => new Promise((r) => (resolve = r))
		});

		const pending = manualSave.save();
		setChangeKey('edited while saving');
		expect(manualSave.status).toBe('saving');
		setDirty(true);

		resolve(true);
		await expect(pending).resolves.toBe(true);
		expect(manualSave.status).toBe('idle');
	});

	test('an edit made during a failing save clears the stale error', async () => {
		let resolve!: (value: boolean) => void;
		const { manualSave, setChangeKey } = setup({
			save: () => new Promise((r) => (resolve = r))
		});

		const pending = manualSave.save();
		setChangeKey('edited while saving');
		manualSave.syncChange('edited while saving');
		resolve(false);

		await expect(pending).resolves.toBe(false);
		expect(manualSave.status).toBe('idle');
	});

	test('a server-generated key change keeps the saved status when the form becomes clean', async () => {
		const { manualSave, setChangeKey, setDirty } = setup({
			save: async () => {
				setChangeKey('server revision 2');
				setDirty(false);
				return true;
			}
		});

		await expect(manualSave.save()).resolves.toBe(true);
		expect(manualSave.status).toBe('saved');
	});
});

describe('ManualSave.discard', () => {
	test('calls options.discard and resets the status to idle', async () => {
		const { manualSave, options } = setup({ save: async () => false });
		await manualSave.save();
		expect(manualSave.status).toBe('error');

		manualSave.discard();
		expect(options.discard).toHaveBeenCalledTimes(1);
		expect(manualSave.status).toBe('idle');
	});

	test('does nothing when clean', () => {
		const { manualSave, options, setDirty } = setup();
		setDirty(false);
		manualSave.discard();
		expect(options.discard).not.toHaveBeenCalled();
	});

	test('does nothing while saving', async () => {
		let resolve!: (value: boolean) => void;
		const { manualSave, options } = setup({ save: () => new Promise((r) => (resolve = r)) });
		const pending = manualSave.save();

		manualSave.discard();
		expect(options.discard).not.toHaveBeenCalled();
		expect(manualSave.status).toBe('saving');

		resolve(true);
		await pending;
	});
});

describe('ManualSave navigation guard', () => {
	test('cancels an unload while dirty without asking', () => {
		const confirmSpy = vi.fn(() => true);
		vi.stubGlobal('confirm', confirmSpy);
		const { navigate } = setup();
		const cancel = navigate(true);
		expect(cancel).toHaveBeenCalledTimes(1);
		expect(confirmSpy).not.toHaveBeenCalled();
	});

	test('cancels an in-app navigation when the user declines', () => {
		vi.stubGlobal(
			'confirm',
			vi.fn(() => false)
		);
		const { navigate } = setup();
		expect(navigate()).toHaveBeenCalledTimes(1);
	});

	test('allows an in-app navigation when the user accepts', () => {
		vi.stubGlobal(
			'confirm',
			vi.fn(() => true)
		);
		const { navigate } = setup();
		expect(navigate()).not.toHaveBeenCalled();
	});

	test('stays silent when clean', () => {
		const confirmSpy = vi.fn(() => false);
		vi.stubGlobal('confirm', confirmSpy);
		const { navigate, setDirty } = setup();
		setDirty(false);
		expect(navigate()).not.toHaveBeenCalled();
		expect(navigate(true)).not.toHaveBeenCalled();
		expect(confirmSpy).not.toHaveBeenCalled();
	});

	test('runWithGuardBypassed disables the guard only while the action runs', async () => {
		const confirmSpy = vi.fn(() => false);
		vi.stubGlobal('confirm', confirmSpy);
		const { manualSave, navigate } = setup();
		await manualSave.runWithGuardBypassed(async () => {
			expect(navigate()).not.toHaveBeenCalled();
			expect(navigate(true)).not.toHaveBeenCalled();
			expect(confirmSpy).not.toHaveBeenCalled();
		});

		expect(navigate()).toHaveBeenCalledTimes(1);
	});

	test('runWithGuardBypassed restores the guard when the action rejects', async () => {
		vi.stubGlobal(
			'confirm',
			vi.fn(() => false)
		);
		const { manualSave, navigate } = setup();
		await expect(
			manualSave.runWithGuardBypassed(async () => {
				throw new Error('navigation failed');
			})
		).rejects.toThrow('navigation failed');

		expect(navigate()).toHaveBeenCalledTimes(1);
	});
});
