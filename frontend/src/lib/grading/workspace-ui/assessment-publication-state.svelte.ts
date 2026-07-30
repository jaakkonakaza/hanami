import {
	assessmentNeedsReconciliation,
	assessmentRequiresReview,
	type AssessmentSendResult
} from '$lib/grading/assessment-send-result';
import type { PublicationSettlement } from './assessment-state.svelte';

type AssessmentPublicationOptions = {
	prepare: () => Promise<boolean>;
	publish: () => Promise<AssessmentSendResult>;
	settle: (settlement: PublicationSettlement) => void;
};

export class AssessmentPublicationState {
	readonly #options: AssessmentPublicationOptions;

	sending = $state(false);
	error = $state<'save' | 'send' | 'review-required' | null>(null);
	warning = $state<'reconciliation' | 'delivery-uncertain' | null>(null);

	constructor(options: AssessmentPublicationOptions) {
		this.#options = options;
	}

	async send(): Promise<void> {
		if (this.sending) return;
		this.sending = true;
		this.error = null;
		this.warning = null;
		let settlement: PublicationSettlement = 'cancelled';
		try {
			if (!(await this.#options.prepare())) {
				this.error = 'save';
				return;
			}
			const result = await this.#options.publish();
			if (result.status === 'failed') {
				if (assessmentNeedsReconciliation(result)) {
					this.warning = 'delivery-uncertain';
					settlement = 'delivery-uncertain';
				} else {
					const reviewRequired = assessmentRequiresReview(result);
					this.error = reviewRequired ? 'review-required' : 'send';
					settlement = reviewRequired ? 'review-required' : 'failed';
				}
			} else if (result.status === 'recorded' || result.status === 'already-recorded') {
				settlement = 'recorded';
			} else {
				this.warning = 'reconciliation';
				settlement = 'reconciliation';
			}
		} catch {
			this.warning = 'delivery-uncertain';
			settlement = 'delivery-uncertain';
		} finally {
			this.#options.settle(settlement);
			this.sending = false;
		}
	}

	async retrySave(): Promise<void> {
		const prepared = await this.#options.prepare();
		this.#options.settle('cancelled');
		this.error = prepared ? null : 'save';
	}
}
