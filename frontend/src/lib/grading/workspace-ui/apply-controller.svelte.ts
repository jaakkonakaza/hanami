import { generatedId } from '$lib/utils/generated-id';
import {
	annotationId,
	categoryId as annotationCategoryId,
	isEmptyAnnotation,
	newAnnotation,
	phraseId as annotationPhraseId,
	setCategoryId,
	setContentFromHtml,
	setPhraseId,
	setTone,
	setStaffOnly,
	type SourceRegion
} from '$lib/annotations/annotations';
import { escapeHtml } from '$lib/utils/html';
import type { ReviewState } from '$lib/review/review-state.svelte';
import type { AnnotationTone } from '$lib/annotations/models';
import type { RubricCategory, RubricPhrase } from '$lib/grading/rubric-model';
import { appliedPhraseIds, localized } from '$lib/grading/rubric';
import type { AssessmentState } from './assessment-state.svelte';

/** Code selection waiting for a rubric phrase. */
export type PendingSelection = SourceRegion & { fileKey: string };

export type AppliedRef =
	| { kind: 'annotation'; fileKey: string; id: string }
	| { kind: 'item'; categoryId: string; id: string };

export type ApplyResult =
	| ({ applied: true } & AppliedRef)
	/** The phrase already points to existing feedback. */
	| { applied: false; existing: AppliedRef }
	/** The phrase is waiting for a code selection or a general-feedback choice. */
	| { applied: false; pending: true };

export type CardApi = {
	clearSelection: () => void;
	appendToAnnotation: (annotationId: string, html: string) => boolean;
	focusAnnotation: (annotationId: string) => void;
};

/** Applies rubric phrases to the focused annotation, code selection, or category. */
export class ApplyController {
	#review: ReviewState;
	#astate: AssessmentState;
	readonly #cardApi: (fileKey: string) => CardApi | undefined;

	selection = $state<PendingSelection | null>(null);

	/** A phrase waiting for its target: applied when an annotation editor
	 *  gains focus, made general through the phrase bank's prompt, or
	 *  cancelled (Esc, step switch). */
	pending = $state<{ category: RubricCategory; phrase: RubricPhrase; lang: string } | null>(null);

	constructor(opts: {
		review: ReviewState;
		astate: AssessmentState;
		cardApi: (fileKey: string) => CardApi | undefined;
	}) {
		this.#review = opts.review;
		this.#astate = opts.astate;
		this.#cardApi = opts.cardApi;
	}

	reportSelection(fileKey: string, selection: SourceRegion | null): void {
		if (selection !== null) {
			this.selection = { fileKey, ...selection };
		} else if (this.selection?.fileKey === fileKey) {
			this.selection = null;
		}
	}

	appliedPhraseIds(categoryId: string): Set<string> {
		return appliedPhraseIds(
			categoryId,
			this.#astate.selections[categoryId],
			this.#review.doc.fileAnnotations
		);
	}

	findApplied(categoryId: string, phraseId: string): AppliedRef | null {
		const item = this.#astate.selections[categoryId]?.items.find(
			(candidate) => candidate.phraseId === phraseId
		);
		if (item) return { kind: 'item', categoryId, id: item.id };
		for (const [fileKey, annotations] of Object.entries(this.#review.doc.fileAnnotations)) {
			const annotation = annotations.find(
				(candidate) =>
					annotationCategoryId(candidate) === categoryId &&
					annotationPhraseId(candidate) === phraseId
			);
			if (annotation) return { kind: 'annotation', fileKey, id: annotationId(annotation) };
		}
		return null;
	}

	#focusedAnnotation(): { fileKey: string; id: string } | null {
		if (typeof document === 'undefined') return null;
		const card = document.activeElement?.closest('[data-annotation-id]');
		const id = card?.getAttribute('data-annotation-id');
		if (!id) return null;
		for (const [fileKey, annotations] of Object.entries(this.#review.doc.fileAnnotations)) {
			if (annotations.some((candidate) => annotationId(candidate) === id)) return { fileKey, id };
		}
		return null;
	}

	applyPhrase(
		category: RubricCategory,
		phrase: RubricPhrase,
		lang: string,
		opts: { force?: boolean } = {}
	): ApplyResult | null {
		if (this.#astate.readonly) return null;
		if (!opts.force) {
			const existing = this.findApplied(category.id, phrase.id);
			if (existing) {
				this.pending = null;
				return { applied: false, existing };
			}
		}
		const landed = this.#applyToEditorOrSelection(category, phrase, lang);
		if (landed) {
			this.pending = null;
			return landed;
		}
		this.pending = { category, phrase, lang };
		return { applied: false, pending: true };
	}

	applyPending(): ApplyResult | null {
		const pending = this.pending;
		if (!pending) return null;
		const landed = this.#applyToEditorOrSelection(pending.category, pending.phrase, pending.lang, {
			onlyEmptyEditor: true
		});
		if (landed) this.pending = null;
		return landed;
	}

	confirmPendingGeneral(): ApplyResult | null {
		const pending = this.pending;
		if (!pending) return null;
		const categorySelection = this.#astate.selections[pending.category.id];
		if (!categorySelection) return null;
		const id = generatedId();
		const text = localized(pending.phrase.text, pending.lang);
		categorySelection.items = [
			...categorySelection.items,
			{
				id,
				phraseId: pending.phrase.id,
				tone: pending.phrase.tone ?? 'note',
				content: `<p>${escapeHtml(text)}</p>`
			}
		];
		this.pending = null;
		return { applied: true, kind: 'item', categoryId: pending.category.id, id };
	}

	cancelPending(): void {
		this.pending = null;
	}

	#applyToEditorOrSelection(
		category: RubricCategory,
		phrase: RubricPhrase,
		lang: string,
		opts: { onlyEmptyEditor?: boolean } = {}
	): ApplyResult | null {
		const text = localized(phrase.text, lang);

		const focused = this.#focusedAnnotation();
		if (focused) {
			const annotation = this.#review.doc.fileAnnotations[focused.fileKey]?.find(
				(candidate) => annotationId(candidate) === focused.id
			);
			// An annotation carries at most one phrase link. When the focused
			// one already belongs to a different phrase, appending here would leave
			// the new phrase without a highlight or points. Use the selection or
			// pending path instead.
			const focusedPhrase = annotation ? annotationPhraseId(annotation) : null;
			const eligible =
				annotation !== undefined &&
				(focusedPhrase == null || focusedPhrase === phrase.id) &&
				(!opts.onlyEmptyEditor || isEmptyAnnotation(annotation));
			if (annotation && eligible) {
				setCategoryId(annotation, category.id);
				setPhraseId(annotation, phrase.id);
				setTone(annotation, phrase.tone ?? 'note');
				const html = `<p>${escapeHtml(text)}</p>`;
				if (!this.#cardApi(focused.fileKey)?.appendToAnnotation(focused.id, html)) {
					setContentFromHtml(annotation, `<p>${escapeHtml(text)}</p>`);
				}
				return { applied: true, kind: 'annotation', ...focused };
			}
		}

		const selection = this.selection;
		if (selection !== null) {
			const { fileKey, ...region } = selection;
			const annotation = newAnnotation(region, {
				contentHtml: `<p>${escapeHtml(text)}</p>`,
				categoryId: category.id,
				phraseId: phrase.id,
				tone: phrase.tone ?? 'note'
			});
			const id = annotationId(annotation);
			this.#review.setAnnotationsFor(fileKey, [
				...this.#review.annotationsFor(fileKey),
				annotation
			]);
			const api = this.#cardApi(fileKey);
			api?.clearSelection();
			api?.focusAnnotation(id);
			this.selection = null;
			return { applied: true, kind: 'annotation', fileKey, id };
		}

		return null;
	}

	removeItem(categoryId: string, itemId: string): void {
		const selection = this.#astate.selections[categoryId];
		if (!selection) return;
		selection.items = selection.items.filter((item) => item.id !== itemId);
	}

	setItemContent(categoryId: string, itemId: string, content: string): void {
		const item = this.#astate.selections[categoryId]?.items.find((i) => i.id === itemId);
		if (item) item.content = content;
	}

	setItemTone(categoryId: string, itemId: string, tone: AnnotationTone): void {
		if (tone === 'info') return;
		const item = this.#astate.selections[categoryId]?.items.find(
			(candidate) => candidate.id === itemId
		);
		if (item) item.tone = tone;
	}

	setAnnotationTone(fileKey: string, id: string, tone: AnnotationTone): void {
		const annotation = this.#review
			.annotationsFor(fileKey)
			.find((candidate) => annotationId(candidate) === id);
		if (annotation) setTone(annotation, tone);
	}

	setAnnotationContent(fileKey: string, id: string, content: string): void {
		this.#review.setAnnotationContent(fileKey, id, content);
	}

	setAnnotationStaffOnly(fileKey: string, id: string, staffOnly: boolean): void {
		const annotation = this.#review
			.annotationsFor(fileKey)
			.find((candidate) => annotationId(candidate) === id);
		if (annotation) setStaffOnly(annotation, staffOnly);
	}

	removeAnnotation(fileKey: string, id: string): void {
		this.#review.setAnnotationsFor(
			fileKey,
			this.#review.annotationsFor(fileKey).filter((annotation) => annotationId(annotation) !== id)
		);
	}
}
