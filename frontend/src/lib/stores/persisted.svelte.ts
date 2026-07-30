import { browser } from '$app/env';
import { untrack } from 'svelte';

/**
 * LocalStorage-backed state for client settings. Server rendering uses the
 * defaults. Stored values must match a known key and its default value's type.
 */
export type PersistedState<T> = {
	readonly value: T;
	readonly isDefault: boolean;
	reset(): void;
	dispose(): void;
};

export type PersistedStateOptions<T> = {
	initial?: Partial<T> | null;
	onChange?: (value: T) => void;
};

/** Merges valid, type-matching stored values over the defaults. */
export const mergeStored = <T extends Record<string, unknown>>(
	defaults: T,
	raw: string | null
): T => {
	const merged = structuredClone(defaults);
	if (raw === null) return merged;
	let parsed: unknown;
	try {
		parsed = JSON.parse(raw);
	} catch {
		return merged;
	}
	if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) return merged;
	for (const [key, value] of Object.entries(parsed)) {
		if (!(key in defaults)) continue;
		const fallback = defaults[key];
		if (value === null || Array.isArray(value) !== Array.isArray(fallback)) continue;
		if (typeof value !== typeof fallback) continue;
		(merged as Record<string, unknown>)[key] = value;
	}
	return merged;
};

const safeRead = (key: string): string | null => {
	try {
		return localStorage.getItem(key);
	} catch {
		return null;
	}
};

export function persistedState<T extends Record<string, unknown>>(
	key: string,
	defaults: T,
	options: PersistedStateOptions<T> = {}
): PersistedState<T> {
	const defaultsJson = JSON.stringify(defaults);
	const initialRaw =
		options.initial != null ? JSON.stringify(options.initial) : browser ? safeRead(key) : null;
	const state = $state<T>(mergeStored(defaults, initialRaw));

	let dispose = () => {};
	if (browser) {
		dispose = $effect.root(() => {
			let firstRun = true;
			$effect(() => {
				// Reading the snapshot tracks nested mutations.
				const snapshot = $state.snapshot(state) as T;
				const json = JSON.stringify(snapshot);
				if (firstRun) {
					firstRun = false;
					return;
				}
				try {
					localStorage.setItem(key, json);
				} catch {
					// Storage failures leave the in-memory state usable.
				}
				untrack(() => options.onChange?.(snapshot));
			});
		});
	}

	return {
		get value() {
			return state;
		},
		get isDefault() {
			// mergeStored preserves the defaults' key order.
			return JSON.stringify($state.snapshot(state)) === defaultsJson;
		},
		reset() {
			Object.assign(state, structuredClone(defaults));
		},
		dispose() {
			dispose();
		}
	};
}
