type PendingWork = {
	start: () => void;
	reject: (error: Error) => void;
};

export class WorkCapacityError extends Error {
	constructor() {
		super('Server work capacity exceeded');
		this.name = 'WorkCapacityError';
	}
}

export class WorkLimiter {
	#active = 0;
	readonly #queue: PendingWork[] = [];

	constructor(
		readonly concurrency: number,
		readonly queueCapacity: number
	) {
		if (!Number.isInteger(concurrency) || concurrency < 1)
			throw new RangeError('Invalid concurrency');
		if (!Number.isInteger(queueCapacity) || queueCapacity < 0) {
			throw new RangeError('Invalid queue capacity');
		}
	}

	run<T>(work: () => Promise<T>): Promise<T> {
		return new Promise<T>((resolve, reject) => {
			const start = () => {
				this.#active++;
				void Promise.resolve()
					.then(work)
					.then(resolve, reject)
					.finally(() => this.#complete());
			};
			if (this.#active < this.concurrency) {
				start();
				return;
			}
			if (this.#queue.length >= this.queueCapacity) {
				reject(new WorkCapacityError());
				return;
			}
			this.#queue.push({ start, reject });
		});
	}

	clear(): void {
		for (const pending of this.#queue.splice(0)) pending.reject(new WorkCapacityError());
	}

	#complete(): void {
		this.#active--;
		this.#queue.shift()?.start();
	}
}
