export type AttachOptions = {
	/** Change signature watched by the autosaver. */
	fingerprint: () => string;
	/** Checked before the fingerprint and baseline. Enabling a disabled watcher
	 *  seeds a fresh baseline instead of reporting an edit. */
	enabled?: () => boolean;
	onChange: () => void;
};

/** Shared debounce and fingerprint watcher for review and assessment state. */
export class Autosaver {
	readonly #delayMs: number;
	#timeout: ReturnType<typeof setTimeout> | undefined;

	constructor(delayMs: number) {
		this.#delayMs = delayMs;
	}

	schedule(run: () => void): void {
		clearTimeout(this.#timeout);
		this.#timeout = setTimeout(() => {
			this.#timeout = undefined;
			run();
		}, this.#delayMs);
	}

	cancel(): void {
		clearTimeout(this.#timeout);
		this.#timeout = undefined;
	}

	timerPending(): boolean {
		return this.#timeout !== undefined;
	}

	/**
	 * Call inside a component or effect root. The first enabled flush seeds the
	 * baseline; later fingerprint changes call `onChange`. Disabled flushes do
	 * not read the baseline, so enabling the watcher is not treated as an edit.
	 */
	attach(options: AttachOptions): void {
		let last: string | undefined;
		$effect(() => {
			if (options.enabled && !options.enabled()) return;
			const fingerprint = options.fingerprint();
			if (last === fingerprint) return;
			const firstRun = last === undefined;
			last = fingerprint;
			if (firstRun) return;
			options.onChange();
		});
	}
}
