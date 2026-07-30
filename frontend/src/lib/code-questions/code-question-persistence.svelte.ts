import type { SaveStatusState } from '$lib/stores/save-status.svelte';
import type { CodeQuestion } from './model';
import type { CodeQuestionRetentionDays } from './constants';

export type CodeQuestionSaveInput = {
	courseId: number;
	requestId: string;
	title: string;
	retentionDays: CodeQuestionRetentionDays;
	questions: CodeQuestion[];
};

type SaveSnapshot = {
	fingerprint: string;
	input: CodeQuestionSaveInput;
};

type SaveResult = { status: 'saved'; updatedAtMillis: number } | { status: 'conflict' };

export class CodeQuestionPersistence {
	revision = $state(0);
	conflicted = $state(false);
	#inFlight: Promise<boolean> | null = null;

	constructor(
		initialRevision: number,
		private readonly saveStatus: SaveStatusState,
		private readonly snapshot: () => SaveSnapshot,
		private readonly submit: (
			input: CodeQuestionSaveInput & { expectedUpdatedAtMillis: number }
		) => Promise<SaveResult>,
		private readonly scheduleRetry: () => void
	) {
		this.revision = initialRevision;
	}

	markUnsaved(): void {
		if (!this.conflicted) this.saveStatus.value = 'unsaved';
	}

	adoptRevision(revision: number): void {
		this.revision = revision;
	}

	save(): Promise<boolean> {
		if (this.conflicted) return Promise.resolve(false);
		if (this.#inFlight) return this.#inFlight;
		const savedSnapshot = this.snapshot();
		this.saveStatus.value = 'saving';
		this.#inFlight = this.performSave(savedSnapshot).finally(() => {
			this.#inFlight = null;
		});
		return this.#inFlight;
	}

	private async performSave(savedSnapshot: SaveSnapshot): Promise<boolean> {
		try {
			const result = await this.submit({
				...savedSnapshot.input,
				expectedUpdatedAtMillis: this.revision
			});
			if (result.status === 'conflict') {
				this.conflicted = true;
				this.saveStatus.value = 'conflict';
				return false;
			}
			this.revision = result.updatedAtMillis;
			if (this.snapshot().fingerprint === savedSnapshot.fingerprint) {
				this.saveStatus.value = 'saved';
			} else {
				this.saveStatus.value = 'unsaved';
				this.scheduleRetry();
			}
			return true;
		} catch {
			this.saveStatus.value = 'error';
			return false;
		}
	}
}
