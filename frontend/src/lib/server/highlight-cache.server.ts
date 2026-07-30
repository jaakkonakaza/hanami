import { WorkLimiter } from './work-limiter';

type HighlightCacheEntry = {
	value: Promise<unknown>;
	expiresAt: number;
	weight: number;
};

const MAX_ENTRIES = 64;
const MAX_BYTES = 32 * 1024 * 1024;
/** One entry must never be able to evict the whole cache to make room for itself. */
const MAX_ENTRY_BYTES = MAX_BYTES / 8;
/** Highlighting expands source into per-line and per-token records. Admission and the in-flight
 *  weight are budgeted in that expanded currency, the same unit `weightOf` reports. */
const WEIGHT_PER_SOURCE_BYTE = 16;
const TTL_MILLIS = 60 * 60_000;

class HighlightCache {
	readonly #entries = new Map<string, HighlightCacheEntry>();
	#bytes = 0;

	get<T>(
		namespace: string,
		key: string,
		sourceBytes: number,
		load: () => Promise<T>,
		weightOf: (value: T) => number
	): Promise<T> {
		const namespacedKey = `${namespace}:${key}`;
		const now = Date.now();
		const cached = this.#entries.get(namespacedKey);
		if (cached && cached.expiresAt > now) {
			this.#entries.delete(namespacedKey);
			this.#entries.set(namespacedKey, cached);
			return cached.value as Promise<T>;
		}
		if (cached) this.#delete(namespacedKey, cached);

		const value = highlightWork.run(load);
		const estimatedWeight = sourceBytes * WEIGHT_PER_SOURCE_BYTE;
		if (estimatedWeight <= MAX_ENTRY_BYTES) {
			const entry: HighlightCacheEntry = {
				value,
				expiresAt: now + TTL_MILLIS,
				weight: estimatedWeight
			};
			this.#entries.set(namespacedKey, entry);
			this.#bytes += entry.weight;
			this.#evict();
			void value.then(
				(result) => {
					const current = this.#entries.get(namespacedKey);
					if (current?.value !== value) return;
					const weight = weightOf(result);
					if (weight > MAX_ENTRY_BYTES) {
						this.#delete(namespacedKey, current);
						return;
					}
					this.#bytes += weight - current.weight;
					current.weight = weight;
					this.#evict();
				},
				() => {
					const current = this.#entries.get(namespacedKey);
					if (current?.value === value) this.#delete(namespacedKey, current);
				}
			);
		}
		return value;
	}

	#delete(key: string, entry: HighlightCacheEntry): void {
		if (!this.#entries.delete(key)) return;
		this.#bytes -= entry.weight;
	}

	#evict(): void {
		while (this.#entries.size > MAX_ENTRIES || this.#bytes > MAX_BYTES) {
			const oldest = this.#entries.keys().next().value;
			if (oldest === undefined) break;
			this.#delete(oldest, this.#entries.get(oldest)!);
		}
	}
}

const highlightWork = new WorkLimiter(4, 64);
const highlightCache = new HighlightCache();

export function cachedHighlight<T>(
	namespace: string,
	key: string,
	sourceBytes: number,
	load: () => Promise<T>,
	weightOf: (value: T) => number
): Promise<T> {
	return highlightCache.get(namespace, key, sourceBytes, load, weightOf);
}
