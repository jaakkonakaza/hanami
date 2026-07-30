import type { Document } from '$lib/documents/schema';
import type { SaveStatusState } from '$lib/stores/save-status.svelte';
import { Autosaver } from './autosaver.svelte';
import { nonEmptyAnnotationEntries } from './review-document';

export type SaveDocumentFn = (input: {
	courseId: number;
	studentId: string;
	documentId: string | null;
	expectedUpdatedAtMillis: number | null;
	document: Document;
}) => Promise<
	| {
			success: true;
			documentId: string;
			updatedAtMillis?: number | null;
	  }
	| {
			success: false;
			conflict?: boolean;
	  }
>;

type ReviewPersistenceOptions = {
	courseId: number;
	studentId: string;
	documentId: string | null;
	updatedAtMillis: number | null;
	document: () => Document;
	saveStatus: SaveStatusState;
	saveDocument: SaveDocumentFn;
	onDocumentCreated?: (id: string) => void;
};

export class ReviewPersistence {
	documentId = $state<string | null>(null);
	updatedAtMillis = $state<number | null>(null);
	conflicted = $state(false);

	readonly #courseId: number;
	readonly #studentId: string;
	readonly #document: () => Document;
	readonly #saveStatus: SaveStatusState;
	readonly #saveDocument: SaveDocumentFn;
	readonly #onDocumentCreated?: (id: string) => void;
	readonly #autosaver = new Autosaver(1500);
	#active = true;
	#editGeneration = 0;
	/** The edit generation covered by the last successful save; -1 before one exists. */
	#lastSavedGeneration = -1;
	#saveRunning = false;
	#saveQueue: ((success: boolean) => void)[] = [];

	constructor(options: ReviewPersistenceOptions) {
		this.#courseId = options.courseId;
		this.#studentId = options.studentId;
		this.documentId = options.documentId;
		this.updatedAtMillis = options.updatedAtMillis;
		this.#document = options.document;
		this.#saveStatus = options.saveStatus;
		this.#saveDocument = options.saveDocument;
		this.#onDocumentCreated = options.onDocumentCreated;
	}

	markUnsaved(): void {
		this.#editGeneration += 1;
		if (this.conflicted) {
			this.#setStatus('conflict');
			return;
		}
		this.#setStatus('unsaved');
		this.#autosaver.schedule(() => void this.save());
	}

	save(): Promise<boolean> {
		if (this.conflicted) return Promise.resolve(false);
		this.#autosaver.cancel();
		return new Promise((resolve) => {
			this.#saveQueue.push(resolve);
			if (!this.#saveRunning) void this.#drainSaveQueue();
		});
	}

	dispose(): void {
		this.#active = false;
		this.#autosaver.cancel();
	}

	acceptRevision(updatedAtMillis: number): void {
		this.updatedAtMillis = updatedAtMillis;
	}

	markConflict(): void {
		this.#autosaver.cancel();
		this.conflicted = true;
		this.#setStatus('conflict');
	}

	attach(fingerprint: () => string, onChange: () => void): void {
		this.#autosaver.attach({ fingerprint, onChange });
	}

	async #drainSaveQueue(): Promise<void> {
		this.#saveRunning = true;
		while (this.#saveQueue.length > 0) {
			const waiters = this.#saveQueue.splice(0);
			// A save requested while another was in flight covers the same edits when no edit arrived
			// in between, so it settles from the completed save instead of posting a byte-identical
			// document again. An autosave racing the email preflight is the common case.
			const success =
				this.documentId !== null && this.#editGeneration === this.#lastSavedGeneration
					? true
					: await this.#persistCurrentDocument();
			for (const resolve of waiters) resolve(success);
			await Promise.resolve();
		}
		this.#saveRunning = false;
	}

	async #persistCurrentDocument(): Promise<boolean> {
		if (this.conflicted) return false;
		const generation = this.#editGeneration;
		this.#setStatus('saving');
		let result: Awaited<ReturnType<SaveDocumentFn>>;
		try {
			const snapshot = $state.snapshot(this.#document()) as Document;
			result = await this.#saveDocument({
				courseId: this.#courseId,
				studentId: this.#studentId,
				documentId: this.documentId,
				expectedUpdatedAtMillis: this.updatedAtMillis,
				document: {
					...snapshot,
					fileAnnotations: nonEmptyAnnotationEntries(snapshot.fileAnnotations)
				}
			});
		} catch {
			this.#setStatus('error');
			return false;
		}
		if (!result.success) {
			if (result.conflict) this.markConflict();
			else this.#setStatus('error');
			return false;
		}
		if (result.updatedAtMillis != null) this.updatedAtMillis = result.updatedAtMillis;
		this.#lastSavedGeneration = generation;
		if (this.documentId === null) {
			this.documentId = result.documentId;
			if (this.#active) {
				try {
					this.#onDocumentCreated?.(result.documentId);
				} catch (error) {
					console.error('Updating the URL for a newly created feedback document failed', error);
				}
			}
		}
		this.#setStatus(generation === this.#editGeneration ? 'saved' : 'unsaved');
		return true;
	}

	#setStatus(status: SaveStatusState['value']): void {
		if (this.#active) this.#saveStatus.value = status;
	}
}
