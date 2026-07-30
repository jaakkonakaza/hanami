import { SvelteMap, SvelteSet } from 'svelte/reactivity';
import type { FileRef } from '$lib/submissions/model/file-ref';
import { fileKey } from '$lib/submissions/model/file-ref';
import type { LoadedFile, LoadFilesFn, LoadFilesInput } from './review-files';

const REVIEW_FILE_CACHE_MAX_BYTES = 48 * 1024 * 1024;
export const REVIEW_FILE_LOAD_CONCURRENCY = 2;

type CacheEntry = LoadedFile | 'loading' | 'error';

type ReviewFileCacheOptions = {
	maxBytes?: number;
	retainedKeys?: () => Iterable<string>;
};

export class ReviewFileCache {
	readonly #inflight = new SvelteMap<string, Promise<void>>();
	readonly #weights = new SvelteMap<string, number>();
	readonly #lru = new SvelteMap<string, true>();
	readonly #activeKeys = new SvelteMap<string, number>();
	readonly #maxBytes: number;
	readonly #retainedKeys: () => Iterable<string>;
	#cachedBytes = 0;
	#generation = 0;
	#disposed = false;

	constructor(
		private readonly courseId: number,
		private readonly loadFiles: LoadFilesFn,
		readonly entries = new SvelteMap<string, CacheEntry>(),
		options: ReviewFileCacheOptions = {}
	) {
		this.#maxBytes = options.maxBytes ?? REVIEW_FILE_CACHE_MAX_BYTES;
		if (!Number.isSafeInteger(this.#maxBytes) || this.#maxBytes < 1) {
			throw new RangeError('Review file cache size must be a positive safe integer');
		}
		this.#retainedKeys = options.retainedKeys ?? (() => []);
	}

	get cachedBytes(): number {
		return this.#cachedBytes;
	}

	get maxBytes(): number {
		return this.#maxBytes;
	}

	seed(files: LoadedFile[]): void {
		for (const file of files) this.#store(file);
		this.prune();
	}

	prefetch(refs: FileRef[]): void {
		void this.loadMany(refs);
	}

	async loadMany(
		refs: readonly FileRef[],
		concurrency = REVIEW_FILE_LOAD_CONCURRENCY
	): Promise<void> {
		if (this.#disposed || refs.length === 0) return;
		if (!Number.isSafeInteger(concurrency) || concurrency < 1) {
			throw new RangeError('Review file load concurrency must be a positive safe integer');
		}
		const groups = new SvelteMap<string, { ref: FileRef; filenames: SvelteSet<string> }>();
		for (const ref of refs) {
			const key = fileKey(ref);
			this.#activate(key);
			const existing = this.entries.get(key);
			if (isLoadedFile(existing)) {
				this.#touch(key);
				continue;
			}
			if (existing === undefined || existing === 'error') {
				this.entries.set(key, 'loading');
			}
			const groupKey = submissionKey(ref);
			const group = groups.get(groupKey);
			if (group) group.filenames.add(ref.filename);
			else groups.set(groupKey, { ref, filenames: new SvelteSet([ref.filename]) });
		}

		const work = [...groups.values()];
		let next = 0;
		const workers = Array.from({ length: Math.min(concurrency, work.length) }, async () => {
			while (!this.#disposed && next < work.length) {
				const group = work[next++];
				await this.#loadFiles(group.ref, [...group.filenames]);
			}
		});
		try {
			await Promise.all(workers);
			for (const ref of refs) this.#finishRequestedFile(ref);
		} finally {
			for (const ref of refs) this.#deactivate(fileKey(ref));
			this.prune();
		}
	}

	async load(ref: FileRef): Promise<LoadedFile | null> {
		if (this.#disposed) return null;
		const key = fileKey(ref);
		const existing = this.entries.get(key);
		if (isLoadedFile(existing)) {
			this.#touch(key);
			return existing;
		}

		this.#activate(key);
		if (existing === undefined || existing === 'error') this.entries.set(key, 'loading');
		try {
			await this.#loadFiles(ref, [ref.filename]);
			return this.#finishRequestedFile(ref);
		} finally {
			this.#deactivate(key);
			this.prune();
		}
	}

	prune(): void {
		const retained = new SvelteSet([...this.#retainedKeys(), ...this.#activeKeys.keys()]);
		for (const key of this.#lru.keys()) {
			if (this.#cachedBytes <= this.#maxBytes) break;
			if (retained.has(key)) continue;
			this.#remove(key);
		}
		for (const [key, entry] of this.entries) {
			if ((entry === 'error' || entry === 'loading') && !retained.has(key)) {
				this.entries.delete(key);
			}
		}
	}

	dispose(): void {
		this.#disposed = true;
		this.#generation++;
		this.#inflight.clear();
		this.#activeKeys.clear();
		this.#weights.clear();
		this.#lru.clear();
		this.#cachedBytes = 0;
		this.entries.clear();
	}

	async #loadFiles(ref: FileRef, filenames: string[]): Promise<void> {
		const key = requestKey(ref, filenames);
		let flight = this.#inflight.get(key);
		if (!flight) {
			flight = this.#fetchFiles(ref, filenames, key, this.#generation);
			this.#inflight.set(key, flight);
		}
		await flight;
	}

	async #fetchFiles(
		ref: FileRef,
		filenames: string[],
		key: string,
		generation: number
	): Promise<void> {
		try {
			const input: LoadFilesInput = {
				courseId: this.courseId,
				weekId: ref.weekId,
				module: ref.module,
				exerciseId: ref.exerciseId,
				submissionId: ref.submissionId,
				filenames
			};
			const files = await this.loadFiles(input).catch(() => null);
			if (files === null) return;
			if (this.#disposed || generation !== this.#generation) return;
			for (const file of files) this.#store(file);
		} finally {
			if (generation === this.#generation) this.#inflight.delete(key);
		}
	}

	#finishRequestedFile(ref: FileRef): LoadedFile | null {
		const key = fileKey(ref);
		const loaded = this.entries.get(key);
		if (isLoadedFile(loaded)) {
			this.#touch(key);
			return loaded;
		}
		if (!this.#disposed) this.entries.set(key, 'error');
		return null;
	}

	#store(file: LoadedFile): void {
		const previousWeight = this.#weights.get(file.key) ?? 0;
		const weight = loadedFileWeight(file);
		this.entries.set(file.key, file);
		this.#weights.set(file.key, weight);
		this.#cachedBytes += weight - previousWeight;
		this.#touch(file.key);
	}

	#touch(key: string): void {
		this.#lru.delete(key);
		this.#lru.set(key, true);
	}

	#remove(key: string): void {
		this.#cachedBytes -= this.#weights.get(key) ?? 0;
		this.#weights.delete(key);
		this.#lru.delete(key);
		this.entries.delete(key);
	}

	#activate(key: string): void {
		this.#activeKeys.set(key, (this.#activeKeys.get(key) ?? 0) + 1);
	}

	#deactivate(key: string): void {
		const remaining = (this.#activeKeys.get(key) ?? 1) - 1;
		if (remaining === 0) this.#activeKeys.delete(key);
		else this.#activeKeys.set(key, remaining);
	}
}

function submissionKey(ref: FileRef): string {
	return JSON.stringify([ref.weekId, ref.module, ref.exerciseId, ref.submissionId]);
}

function requestKey(ref: FileRef, filenames: string[]): string {
	return `${submissionKey(ref)}:${JSON.stringify([...filenames].sort())}`;
}

function isLoadedFile(entry: CacheEntry | undefined): entry is LoadedFile {
	return entry !== undefined && entry !== 'loading' && entry !== 'error';
}

function loadedFileWeight(file: LoadedFile): number {
	let bytes = 512;
	const add = (value: string | null | undefined) => {
		if (value) bytes += value.length * 2;
	};
	add(file.key);
	add(file.filename);
	add(file.ref.module);
	add(file.submissionTime);
	add(file.submissionHtmlUrl);
	add(file.aplusFeedback);
	for (const tag of file.submissionTags) add(tag);
	add(file.code.paletteId);
	for (const style of file.code.palette) {
		add(style.colorDark);
		add(style.colorLight);
		add(style.colorGithubDark);
		add(style.colorGithubLight);
		add(style.colorCatppuccinLatte);
		add(style.colorCatppuccinMocha);
	}
	for (const line of file.code.lines) {
		bytes += 16;
		for (const token of line.tokens) {
			bytes += 8;
			add(token.text);
		}
	}
	bytes += file.unchangedLines.length * 8;
	if (file.kind === 'image') {
		add(file.image.dataUrl);
		add(file.image.aplusUrl);
	} else if (file.kind === 'download') {
		add(file.download.aplusUrl);
	}
	return bytes;
}
