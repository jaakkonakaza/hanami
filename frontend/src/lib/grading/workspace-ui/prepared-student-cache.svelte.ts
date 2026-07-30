import type { InitialGradingStudent } from '$lib/grading/workspace';
import { SvelteMap } from 'svelte/reactivity';

export type PreparedStudentLoadResult = 'ready' | 'stale' | 'failed';

type LoadingPreparedStudent = {
	status: 'loading';
	submissionId: number | null;
	promise: Promise<PreparedStudentLoadResult>;
};

class LoadingPreparedStudentEntry implements LoadingPreparedStudent {
	readonly status = 'loading' as const;
	readonly submissionId: number | null;
	readonly promise: Promise<PreparedStudentLoadResult>;

	constructor(
		submissionId: number | null,
		load: (entry: LoadingPreparedStudent) => Promise<PreparedStudentLoadResult>
	) {
		this.submissionId = submissionId;
		this.promise = load(this);
	}
}

export type PreparedStudent =
	| LoadingPreparedStudent
	| { status: 'ready'; submissionId: number | null; student: InitialGradingStudent };

type PreparedStudentKey = {
	studentId: number;
	submissionId: number | null;
};

export class PreparedStudentCache {
	readonly #entries = new SvelteMap<number, PreparedStudent>();
	readonly #maxReadyEntries: number;

	constructor(maxReadyEntries = 3) {
		if (!Number.isSafeInteger(maxReadyEntries) || maxReadyEntries <= 0) {
			throw new RangeError('prepared student cache size must be a positive safe integer');
		}
		this.#maxReadyEntries = maxReadyEntries;
	}

	get(studentId: number): PreparedStudent | undefined {
		return this.#entries.get(studentId);
	}

	discardReady(studentId: number): void {
		if (this.#entries.get(studentId)?.status === 'ready') this.#entries.delete(studentId);
	}

	get hasLoading(): boolean {
		return [...this.#entries.values()].some((entry) => entry.status === 'loading');
	}

	load(
		key: PreparedStudentKey,
		loader: () => Promise<InitialGradingStudent>
	): Promise<PreparedStudentLoadResult> {
		let cached = this.#entries.get(key.studentId);
		if (cached && cached.submissionId !== key.submissionId) {
			this.#entries.delete(key.studentId);
			cached = undefined;
		}
		if (cached?.status === 'ready') return Promise.resolve('ready');
		if (cached?.status === 'loading') return cached.promise;

		const loading = new LoadingPreparedStudentEntry(key.submissionId, (entry) =>
			Promise.resolve()
				.then(loader)
				.then((student) => {
					if (this.#entries.get(key.studentId) !== entry) return 'stale' as const;
					this.cacheReady(student, key.submissionId);
					return 'ready' as const;
				})
				.catch(() =>
					this.#entries.get(key.studentId) === entry ? ('failed' as const) : ('stale' as const)
				)
				.finally(() => {
					if (this.#entries.get(key.studentId) === entry) {
						this.#entries.delete(key.studentId);
					}
				})
		);
		this.#entries.set(key.studentId, loading);
		return loading.promise;
	}

	private cacheReady(student: InitialGradingStudent, submissionId: number | null): void {
		this.#entries.delete(student.studentId);
		this.#entries.set(student.studentId, {
			status: 'ready',
			submissionId,
			student
		});
		const readyStudentIds = [...this.#entries]
			.filter(([, entry]) => entry.status === 'ready')
			.map(([studentId]) => studentId);
		for (const studentId of readyStudentIds.slice(0, -this.#maxReadyEntries)) {
			this.#entries.delete(studentId);
		}
	}
}
