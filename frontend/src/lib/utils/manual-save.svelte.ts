import { beforeNavigate } from '$app/navigation';
import type { BeforeNavigate } from '@sveltejs/kit';
import { untrack } from 'svelte';

export type ManualSaveStatus = 'idle' | 'saving' | 'saved' | 'error';

export interface ManualSaveOptions {
	isDirty: () => boolean;
	changeKey?: () => unknown;
	save: () => Promise<boolean>;
	discard: () => void;
	unsavedMessage: () => string;
}

export type ManualSaveNavigation = Pick<BeforeNavigate, 'willUnload' | 'cancel'>;

export type ManualSaveControls = Pick<
	ManualSave,
	'status' | 'saving' | 'dirty' | 'save' | 'discard'
>;

export class ManualSave {
	#status = $state<ManualSaveStatus>('idle');
	#bypass = false;
	#lastChangeKey: unknown;
	readonly #options: ManualSaveOptions;

	constructor(
		options: ManualSaveOptions,
		registerGuard: (callback: (navigation: ManualSaveNavigation) => void) => void = beforeNavigate
	) {
		this.#options = options;
		this.#lastChangeKey = options.changeKey?.();
		registerGuard((navigation) => {
			if (this.#bypass || !this.dirty) return;
			if (navigation.willUnload) {
				navigation.cancel();
				return;
			}
			if (!confirm(this.#options.unsavedMessage())) navigation.cancel();
		});
	}

	get status(): ManualSaveStatus {
		return this.#status;
	}

	get saving(): boolean {
		return this.#status === 'saving';
	}

	get dirty(): boolean {
		return this.#options.isDirty();
	}

	async save(): Promise<boolean> {
		if (!this.dirty || this.saving) return false;
		this.#status = 'saving';
		try {
			const success = await this.#options.save();
			if (success) {
				this.#lastChangeKey = this.#options.changeKey?.();
				this.#status = this.dirty ? 'idle' : 'saved';
			} else {
				this.#failSave();
			}
			return success;
		} catch {
			this.#failSave();
			return false;
		}
	}

	discard(): void {
		if (!this.dirty || this.saving) return;
		this.#options.discard();
		this.#status = 'idle';
	}

	async runWithGuardBypassed<T>(action: () => Promise<T>): Promise<T> {
		this.#bypass = true;
		try {
			return await action();
		} finally {
			this.#bypass = false;
		}
	}

	syncChange(changeKey: unknown): void {
		if (!this.#options.changeKey) return;
		if (Object.is(changeKey, this.#lastChangeKey)) return;
		if (this.#status === 'saving') return;
		this.#lastChangeKey = changeKey;
		this.#status = 'idle';
	}

	#failSave(): void {
		this.#status = 'error';
		this.syncChange(this.#options.changeKey?.());
	}
}

export function createManualSave(options: ManualSaveOptions): ManualSave {
	const state = new ManualSave(options);
	$effect(() => {
		const changeKey = options.changeKey?.();
		untrack(() => state.syncChange(changeKey));
	});
	return state;
}
