import type { StaffFeedbackDocument } from './staff-feedbacks';
import type { StaffFeedbackServices } from './staff-feedback-services';

export type StaffFeedbackDeleteResult =
	| { ok: true }
	| { ok: false; conflict: true }
	| { ok: false; conflict?: false; detail?: string };

export class StaffFeedbackDeletionState {
	target = $state<StaffFeedbackDocument | null>(null);
	deleting = $state(false);
	conflicted = $state(false);

	constructor(
		private readonly courseId: number,
		private readonly deleteDocument: StaffFeedbackServices['deleteDocument']
	) {}

	open(target: StaffFeedbackDocument): void {
		if (this.conflicted) return;
		this.target = target;
	}

	close(): void {
		if (!this.deleting) this.target = null;
	}

	async confirm(): Promise<StaffFeedbackDeleteResult> {
		const target = this.target;
		if (!target || this.deleting) return { ok: true };
		this.deleting = true;
		try {
			const result = await this.deleteDocument({
				courseId: this.courseId,
				studentId: target.student.id,
				documentId: target.docId,
				updatedAtMillis: target.updatedAtMillis
			});
			if (result.status === 'conflict') {
				this.target = null;
				this.conflicted = true;
				return { ok: false, conflict: true };
			}
			this.target = null;
			return { ok: true };
		} catch (error) {
			return { ok: false, detail: error instanceof Error ? error.message : undefined };
		} finally {
			this.deleting = false;
		}
	}
}
