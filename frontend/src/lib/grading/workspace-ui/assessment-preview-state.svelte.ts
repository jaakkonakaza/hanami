import type { SanitizedHtml } from '$lib/html/sanitized-html';

export type AssessmentPreview = { html: SanitizedHtml; points: number };

export class AssessmentPreviewState {
	value = $state<AssessmentPreview | null>(null);
	status = $state<'idle' | 'loading' | 'error'>('loading');
	#generation = 0;

	begin(): number {
		this.status = 'loading';
		return ++this.#generation;
	}

	async load(generation: number, request: () => Promise<AssessmentPreview>): Promise<void> {
		try {
			const result = await request();
			if (generation !== this.#generation) return;
			this.value = result;
			this.status = 'idle';
		} catch {
			if (generation === this.#generation) this.status = 'error';
		}
	}

	cancel(generation: number): void {
		if (generation === this.#generation) this.#generation += 1;
	}
}
