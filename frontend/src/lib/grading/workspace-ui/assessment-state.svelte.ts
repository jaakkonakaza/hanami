import { untrack } from 'svelte';
import { SvelteMap } from 'svelte/reactivity';
import {
	annotationId,
	contentMarkdown,
	isEmptyHtml,
	isEmptyAnnotation,
	isStaffOnly,
	categoryId as annotationCategoryId,
	phraseId as annotationPhraseId,
	tone as annotationTone,
	regionOf,
	setCategoryId,
	setPhraseId,
	type Annotation,
	type SourceExcerpt,
	type SourceRegion
} from '$lib/annotations/annotations';
import { htmlToMarkdown, markdownToHtml } from '$lib/utils/markdown';
import { Autosaver } from '$lib/review/autosaver.svelte';
import { mapNonEmptyAnnotations } from '$lib/review/fingerprint';
import type { ReviewState } from '$lib/review/review-state.svelte';
import type { LocalizedText, Rubric, RubricCategory } from '$lib/grading/rubric-model';
import {
	categoryScoreMax,
	gradeTotalMax,
	sameRubricStructure,
	scoreRubric,
	snapGradeToScale,
	type CategorySelection
} from '$lib/grading/rubric';
import { sourceExcerptForRegion, sourceLanguageForFilename } from '$lib/static-code/source-excerpt';
import type {
	AssessmentDraft,
	AssessmentRow,
	StoredAssessment
} from '$lib/grading/assessment-schema';
import type {
	AssessmentSaveConflict,
	AssessmentSaveFailure,
	SaveAssessmentInput,
	SaveAssessmentResult
} from '$lib/grading/assessment-save';
import { roundOptionalNumber } from '$lib/utils/number';

export type AssessmentStatus = 'DRAFT' | 'READY' | 'SENT';
export type SaveState = 'idle' | 'unsaved' | 'saving' | 'saved' | 'error' | 'conflict';
export type PublicationSettlement =
	| 'recorded'
	| 'reconciliation'
	| 'delivery-uncertain'
	| 'review-required'
	| 'failed'
	| 'cancelled';

export type SaveAssessmentFn = (input: SaveAssessmentInput) => Promise<SaveAssessmentResult>;

const MAX_TRANSIENT_RETRIES = 3;

export type RubricRebaseSummary = {
	previousRevision: number | null;
	currentRevision: number | null;
	removedCategories: LocalizedText[];
	detachedPhraseCount: number;
	uncategorizedAnnotationCount: number;
	clearedRatingCount: number;
	clearedScoreCount: number;
};

/**
 * Which side of the conflict is out of date decides what the grader can do about it. A
 * draft-outdated conflict is found at load time: the workspace holds the current rubric, so it can
 * summarize the effects and rebase the draft. A workspace-outdated conflict is found when a save is
 * refused: the refusal proves this workspace's rubric is stale but carries no replacement, so the
 * only way forward is reloading.
 */
export type RubricConflict =
	| ({ kind: 'draft-outdated' } & RubricRebaseSummary)
	| { kind: 'workspace-outdated' };

export type AssessmentStateOptions = {
	courseId: number;
	exerciseId: number;
	studentId: number;
	submissionId: number | null;
	memberIds: number[];
	initialFeedbackLanguage: string;
	feedbackLanguages: readonly string[];
	rubric: Rubric;
	rubricRevision?: number;
	review: ReviewState;
	onSaved?: (status: AssessmentStatus, points: number | null) => void;
	save: SaveAssessmentFn;
};

type CodeSnapshot =
	| { kind: 'unavailable' }
	| { kind: 'empty' }
	| { kind: 'available'; excerpt: SourceExcerpt };

const emptySelection = (): CategorySelection => ({
	items: [],
	pointsOverride: null,
	comment: '',
	grade: null,
	ratingId: null,
	rating: null,
	reviewed: false
});

const toMarkdown = (html: string): string => (html === '' ? '' : htmlToMarkdown(html));

const toHtml = (markdown: string): string => (markdown === '' ? '' : markdownToHtml(markdown));

function sameRegion(left: SourceRegion, right: SourceRegion): boolean {
	return (
		left.startLine === right.startLine &&
		left.startColumn === right.startColumn &&
		left.endLine === right.endLine &&
		left.endColumn === right.endColumn
	);
}

function draftAnnotation(
	annotation: Annotation
): AssessmentDraft['fileAnnotations'][string][number] {
	return {
		id: annotation.id,
		region: { ...annotation.region },
		markdown: annotation.markdown,
		tone: annotation.tone,
		staffOnly: annotation.staffOnly,
		...(annotation.categoryId !== undefined ? { categoryId: annotation.categoryId } : {}),
		...(annotation.phraseId !== undefined ? { phraseId: annotation.phraseId } : {})
	};
}

/**
 * The backend accepts only the grades a scale can express: zero, or the grid counting down from the
 * maximum in steps. Range alone is not enough, so a rebase asks the snapping helper instead.
 */
const gradeFitsCategory = (category: RubricCategory, grade: number): boolean =>
	category.gradeScale != null && snapGradeToScale(grade, category.gradeScale) === grade;

export class AssessmentState {
	readonly courseId: number;
	readonly exerciseId: number;
	readonly studentId: number;
	readonly submissionId: number | null;
	readonly memberIds: number[];
	lockedByOtherGrader = $state(false);

	readonly #rubric: Rubric;
	readonly #categoryById: Readonly<Record<string, RubricCategory>>;
	readonly #phraseToneByCategory: Readonly<
		Record<string, Readonly<Record<string, CategorySelection['items'][number]['tone']>>>
	>;
	readonly #rubricRevision: number | null;
	readonly #feedbackLanguages: readonly string[];
	readonly #review: ReviewState;
	readonly #onSaved?: (status: AssessmentStatus, points: number | null) => void;
	readonly #save: SaveAssessmentFn;
	#revision: string | null = null;
	#assessmentRubricRevision: number | null;
	#sourceSnapshots = new SvelteMap<string, { excerpt: SourceExcerpt; region: SourceRegion }>();
	/** A confirmed rebase must survive transient retries, so consent is held until a save lands. */
	#rebaseAcknowledged = false;

	selections = $state<Record<string, CategorySelection>>({});
	generalFeedback = $state('');
	staffNotes = $state('');
	finalGrade = $state<number | null>(null);
	feedbackLanguage = $state('');
	status = $state<AssessmentStatus | null>(null);
	saveState = $state<SaveState>('idle');
	conflictReason = $state<AssessmentSaveConflict | null>(null);
	saveFailure = $state<AssessmentSaveFailure | null>(null);
	rubricConflict = $state<RubricConflict | null>(null);
	publicationReviewRequired = $state(false);
	publicationLocked = $state(false);
	contentRevision = $state(0);
	loaded = $state(false);
	score = $derived.by(() => {
		const rubric = this.#rubric;
		return scoreRubric(rubric, this.selections, this.fileAnnotations, this.finalGrade);
	});
	categoryScore = $derived.by(() => {
		const rubric = this.#rubric;
		return scoreRubric(rubric, this.selections, this.fileAnnotations);
	});
	points = $derived(this.score.total);
	complete = $derived(this.score.complete);
	incompleteCategoryCount = $derived(
		this.score.categories.filter((category) => !category.complete).length
	);

	#autosaver = new Autosaver(1500);
	#saveQueue: Promise<void> = Promise.resolve();
	#active = true;
	/** Remains set when edits land during an in-flight save. */
	#dirty = false;
	#transientRetries = 0;

	constructor(opts: AssessmentStateOptions) {
		this.courseId = opts.courseId;
		this.exerciseId = opts.exerciseId;
		this.studentId = opts.studentId;
		this.submissionId = opts.submissionId;
		this.memberIds = opts.memberIds;
		this.feedbackLanguage = opts.initialFeedbackLanguage;
		this.#feedbackLanguages = [...opts.feedbackLanguages];
		this.#rubric = opts.rubric;
		this.#categoryById = Object.fromEntries(
			opts.rubric.categories.map((category) => [category.id, category])
		);
		this.#phraseToneByCategory = Object.fromEntries(
			opts.rubric.categories.map((category) => [
				category.id,
				Object.fromEntries(category.phrases.map((phrase) => [phrase.id, phrase.tone ?? 'note']))
			])
		);
		this.#rubricRevision = opts.rubricRevision ?? null;
		this.#assessmentRubricRevision = this.#rubricRevision;
		this.#review = opts.review;
		this.#onSaved = opts.onSaved;
		this.#save = opts.save;
		this.selections = Object.fromEntries(
			opts.rubric.categories.map((category) => [category.id, emptySelection()])
		);
	}

	get readonly(): boolean {
		return (
			this.status === 'SENT' ||
			this.lockedByOtherGrader ||
			this.saveState === 'conflict' ||
			this.publicationReviewRequired ||
			this.publicationLocked
		);
	}

	get canPublish(): boolean {
		return (
			this.status !== 'SENT' &&
			!this.lockedByOtherGrader &&
			!this.publicationReviewRequired &&
			!this.publicationLocked &&
			this.rubricConflict === null &&
			(this.saveState !== 'conflict' || this.conflictReason === 'sending')
		);
	}

	/** The stored revision this workspace has seen, claimed by sends so a conflicted workspace
	 *  cannot publish a row someone else stored. */
	get revision(): string | null {
		return this.#revision;
	}

	get fileAnnotations(): Record<string, Annotation[]> {
		return this.#review.doc.fileAnnotations;
	}

	seed(row: AssessmentRow | null, lockedByOtherGrader = false): void {
		this.lockedByOtherGrader = lockedByOtherGrader;
		const assessment = row?.assessment ?? null;
		this.status = row?.status ?? null;
		if (
			assessment?.feedbackLanguage &&
			this.#feedbackLanguages.includes(assessment.feedbackLanguage)
		) {
			this.feedbackLanguage = assessment.feedbackLanguage;
		}
		this.conflictReason = null;
		this.saveFailure = null;
		this.publicationReviewRequired = false;
		this.publicationLocked = false;
		this.#revision = row?.revision ?? null;
		this.#assessmentRubricRevision = assessment?.rubricRevision ?? this.#rubricRevision ?? null;
		this.selections = Object.fromEntries(
			this.#rubric.categories.map((category) => {
				const stored = assessment?.selections[category.id];
				if (!stored) return [category.id, emptySelection()];
				const selection = {
					...emptySelection(),
					...stored,
					comment: toHtml(stored.comment ?? ''),
					items: (stored.items ?? []).map((item) => ({
						...item,
						tone:
							item.tone ??
							(item.phraseId
								? this.#phraseToneByCategory[category.id]?.[item.phraseId]
								: undefined) ??
							'note',
						content: toHtml(item.content)
					}))
				};
				if ((category.levels?.length ?? 0) > 0) {
					selection.grade = null;
					selection.reviewed = false;
					if (!category.levels?.some((level) => level.id === selection.ratingId)) {
						selection.ratingId = null;
						selection.rating = null;
					}
				} else if (category.gradeScale) {
					selection.pointsOverride = null;
					selection.ratingId = null;
					selection.rating = null;
					selection.reviewed = false;
				} else {
					selection.grade = null;
					selection.ratingId = null;
					selection.rating = null;
				}
				return [category.id, selection];
			})
		);
		this.generalFeedback = toHtml(assessment?.generalFeedback ?? '');
		this.staffNotes = assessment?.staffNotes ?? '';
		this.finalGrade = assessment?.finalGrade ?? null;
		this.#sourceSnapshots.clear();
		for (const [key, annotations] of Object.entries(assessment?.fileAnnotations ?? {})) {
			const copies = annotations.map((annotation) => structuredClone($state.snapshot(annotation)));
			for (const annotation of copies) {
				const excerpt = assessment?.sourceExcerpts[annotation.id];
				if (excerpt) {
					this.#sourceSnapshots.set(annotation.id, {
						excerpt: structuredClone(excerpt),
						region: structuredClone(annotation.region)
					});
				}
			}
			const existing = this.#review.doc.fileAnnotations[key];
			this.#review.doc.fileAnnotations[key] = existing ? [...existing, ...copies] : copies;
		}
		const rubricChanged =
			row?.status !== 'SENT' &&
			assessment?.rubricRevision != null &&
			this.#rubricRevision != null &&
			assessment.rubricRevision !== this.#rubricRevision;
		if (
			rubricChanged &&
			(!assessment.rubricSnapshot || !sameRubricStructure(assessment.rubricSnapshot, this.#rubric))
		) {
			this.rubricConflict = {
				kind: 'draft-outdated',
				...this.#rebaseSummary(assessment)
			};
			this.saveState = 'conflict';
		} else {
			this.rubricConflict = null;
			if (rubricChanged) {
				this.#assessmentRubricRevision = this.#rubricRevision;
			}
		}
		this.loaded = true;
	}

	#rebaseSummary(assessment: StoredAssessment): RubricRebaseSummary {
		const removedCategories =
			assessment.rubricSnapshot?.categories
				.filter((category) => !this.#categoryById[category.id])
				.map((category) => category.title) ?? [];
		let detachedPhraseCount = 0;
		let uncategorizedAnnotationCount = 0;
		let clearedRatingCount = 0;
		let clearedScoreCount = 0;

		for (const [categoryId, selection] of Object.entries(assessment.selections)) {
			const category = this.#categoryById[categoryId];
			if (!category) continue;
			detachedPhraseCount += selection.items.filter(
				(item) =>
					item.phraseId != null && !category.phrases.some((phrase) => phrase.id === item.phraseId)
			).length;
			if (
				selection.ratingId != null &&
				!(category.levels ?? []).some((level) => level.id === selection.ratingId)
			) {
				clearedRatingCount += 1;
			}
			const maximum = categoryScoreMax(this.#rubric, category);
			if (
				selection.pointsOverride != null &&
				(category.gradeScale != null ||
					!(selection.pointsOverride >= 0 && selection.pointsOverride <= maximum))
			) {
				clearedScoreCount += 1;
			}
			if (selection.grade != null && !gradeFitsCategory(category, selection.grade)) {
				clearedScoreCount += 1;
			}
		}
		for (const annotations of Object.values(assessment.fileAnnotations)) {
			for (const annotation of annotations) {
				const categoryId = annotationCategoryId(annotation);
				if (categoryId == null) continue;
				const category = this.#categoryById[categoryId];
				if (!category) {
					uncategorizedAnnotationCount += 1;
					continue;
				}
				const phraseId = annotationPhraseId(annotation);
				if (phraseId != null && !category.phrases.some((phrase) => phrase.id === phraseId)) {
					detachedPhraseCount += 1;
				}
			}
		}
		if (
			assessment.finalGrade != null &&
			(assessment.finalGrade < 0 || assessment.finalGrade > gradeTotalMax(this.#rubric))
		) {
			clearedScoreCount += 1;
		}
		return {
			previousRevision: assessment.rubricRevision ?? null,
			currentRevision: this.#rubricRevision,
			removedCategories,
			detachedPhraseCount,
			uncategorizedAnnotationCount,
			clearedRatingCount,
			clearedScoreCount
		};
	}

	#applyRubricRebase(): void {
		for (const category of this.#rubric.categories) {
			const selection = this.selections[category.id];
			if (!selection) continue;
			const maximum = categoryScoreMax(this.#rubric, category);
			selection.items = selection.items.map((item) =>
				item.phraseId != null && !category.phrases.some((phrase) => phrase.id === item.phraseId)
					? { ...item, phraseId: null }
					: item
			);
			if (
				selection.pointsOverride != null &&
				(category.gradeScale != null ||
					selection.pointsOverride < 0 ||
					selection.pointsOverride > maximum)
			) {
				selection.pointsOverride = null;
			}
			if (selection.grade != null && !gradeFitsCategory(category, selection.grade)) {
				selection.grade = null;
			}
			if (
				selection.ratingId != null &&
				!(category.levels ?? []).some((level) => level.id === selection.ratingId)
			) {
				selection.ratingId = null;
				selection.rating = null;
			}
		}
		for (const annotations of Object.values(this.fileAnnotations)) {
			for (const annotation of annotations) {
				const categoryId = annotationCategoryId(annotation);
				if (categoryId == null) continue;
				const category = this.#categoryById[categoryId];
				if (!category) {
					setCategoryId(annotation, null);
					setPhraseId(annotation, null);
					continue;
				}
				const phraseId = annotationPhraseId(annotation);
				if (phraseId != null && !category.phrases.some((phrase) => phrase.id === phraseId)) {
					setPhraseId(annotation, null);
				}
			}
		}
		if (
			this.finalGrade != null &&
			(this.finalGrade < 0 || this.finalGrade > gradeTotalMax(this.#rubric))
		) {
			this.finalGrade = null;
		}
	}

	#codeSnapshot(key: string, annotation: Annotation): CodeSnapshot {
		const cached = this.#review.cache.get(key);
		if (cached === undefined || cached === 'loading' || cached === 'error') {
			return { kind: 'unavailable' };
		}
		if (cached.kind === 'image') return { kind: 'empty' };
		const excerpt = sourceExcerptForRegion(
			cached.code,
			regionOf(annotation),
			sourceLanguageForFilename(cached.filename)
		);
		return excerpt === null || excerpt.text === ''
			? { kind: 'empty' }
			: { kind: 'available', excerpt };
	}

	input(): AssessmentDraft {
		const fileAnnotations: AssessmentDraft['fileAnnotations'] = {};
		const sourceExcerpts: AssessmentDraft['sourceExcerpts'] = {};
		const nextSourceSnapshots = new SvelteMap<
			string,
			{ excerpt: SourceExcerpt; region: SourceRegion }
		>();
		for (const [key, annotations] of Object.entries(this.#review.doc.fileAnnotations)) {
			const kept = annotations
				.filter((annotation) => !isEmptyAnnotation(annotation))
				.map((annotation) => {
					const copy = structuredClone($state.snapshot(annotation)) as Annotation;
					const snapshot = this.#codeSnapshot(key, annotation);
					if (snapshot.kind === 'available') {
						sourceExcerpts[copy.id] = snapshot.excerpt;
						nextSourceSnapshots.set(copy.id, {
							excerpt: snapshot.excerpt,
							region: structuredClone(copy.region)
						});
					} else if (snapshot.kind === 'unavailable') {
						const previous = this.#sourceSnapshots.get(copy.id);
						if (previous && sameRegion(previous.region, copy.region)) {
							sourceExcerpts[copy.id] = structuredClone(previous.excerpt);
							nextSourceSnapshots.set(copy.id, previous);
						}
					}
					return draftAnnotation(copy);
				});
			if (kept.length > 0) fileAnnotations[key] = kept;
		}
		this.#sourceSnapshots = nextSourceSnapshots;
		const selections = Object.fromEntries(
			Object.entries($state.snapshot(this.selections)).map(([categoryId, selection]) => {
				return [
					categoryId,
					{
						items: selection.items
							.filter((item) => !isEmptyHtml(item.content) || item.phraseId)
							.map((item) => ({
								id: item.id,
								phraseId: item.phraseId,
								tone: item.tone,
								content: toMarkdown(item.content)
							})),
						pointsOverride: roundOptionalNumber(selection.pointsOverride),
						comment: toMarkdown(selection.comment),
						grade: roundOptionalNumber(selection.grade),
						ratingId: selection.ratingId,
						reviewed: selection.reviewed
					}
				];
			})
		);
		return {
			rubricRevision: this.#assessmentRubricRevision,
			feedbackLanguage: this.feedbackLanguage,
			submissionId: this.submissionId,
			selections,
			fileAnnotations,
			sourceExcerpts,
			generalFeedback: toMarkdown(this.generalFeedback),
			staffNotes: this.staffNotes,
			finalGrade: roundOptionalNumber(this.finalGrade)
		};
	}

	markDirty(): void {
		if (this.readonly || !this.loaded) return;
		this.#dirty = true;
		this.saveFailure = null;
		this.#transientRetries = 0;
		this.contentRevision += 1;
		if (this.saveState === 'conflict') return;
		this.saveState = 'unsaved';
		this.#scheduleSave();
	}

	acknowledgeRubricRevision(): Promise<boolean> {
		if (
			this.rubricConflict?.kind !== 'draft-outdated' ||
			this.#rubricRevision == null ||
			this.lockedByOtherGrader ||
			this.status === 'SENT'
		) {
			return Promise.resolve(false);
		}
		this.#autosaver.cancel();
		this.#applyRubricRebase();
		this.#assessmentRubricRevision = this.#rubricRevision;
		this.#rebaseAcknowledged = true;
		this.status = 'DRAFT';
		this.#dirty = true;
		this.contentRevision += 1;
		this.saveState = 'unsaved';
		return this.#queueSave('DRAFT', true);
	}

	#scheduleSave(): void {
		if (!this.#active) return;
		this.#autosaver.schedule(() => void this.save());
	}

	save(status?: 'DRAFT' | 'READY'): Promise<boolean> {
		if (this.saveState === 'conflict') return Promise.resolve(false);
		if (status === 'READY' && !this.complete) return Promise.resolve(false);
		return this.#queueSave(status, false);
	}

	#queueSave(
		status: 'DRAFT' | 'READY' | undefined,
		acknowledgeRubricRevision: boolean,
		allowPublication = false
	): Promise<boolean> {
		const result = this.#saveQueue.then(() =>
			this.#performSave(status, acknowledgeRubricRevision, allowPublication)
		);
		this.#saveQueue = result.then(
			() => undefined,
			() => undefined
		);
		return result;
	}

	async #performSave(
		status: 'DRAFT' | 'READY' | undefined,
		acknowledgeRubricRevision: boolean,
		allowPublication: boolean
	): Promise<boolean> {
		if (
			this.status === 'SENT' ||
			this.lockedByOtherGrader ||
			this.saveState === 'conflict' ||
			(this.publicationLocked && !allowPublication)
		) {
			return false;
		}
		this.#autosaver.cancel();
		const contentRevision = this.contentRevision;
		const points = this.points;
		const nextStatus = status ?? (this.status === 'READY' && this.complete ? 'READY' : 'DRAFT');
		this.saveState = 'saving';
		try {
			const result = await this.#save({
				courseId: this.courseId,
				exerciseId: this.exerciseId,
				studentId: this.studentId,
				assessment: this.input(),
				status: nextStatus,
				expectedRevision: this.#revision,
				acknowledgeRubricRevision: acknowledgeRubricRevision || this.#rebaseAcknowledged
			});
			if (!result.success) {
				this.saveFailure = result.failureReason ?? null;
				if (result.conflictReason) {
					this.#dirty = true;
					this.conflictReason = result.conflictReason;
					this.rubricConflict =
						result.conflictReason === 'stale-rubric' ? { kind: 'workspace-outdated' } : null;
					if (result.conflictReason === 'stale-rubric') this.#rebaseAcknowledged = false;
					this.saveState = 'conflict';
				} else if (result.retryable) this.#onTransientFailure();
				else this.saveState = 'error';
				return false;
			}
			this.#dirty = contentRevision !== this.contentRevision;
			this.#transientRetries = 0;
			this.#revision = result.revision;
			this.#assessmentRubricRevision = result.rubricRevision ?? this.#rubricRevision;
			this.#rebaseAcknowledged = false;
			this.conflictReason = null;
			this.saveFailure = null;
			this.rubricConflict = null;
			this.status = nextStatus;
			this.saveState = this.#dirty ? 'unsaved' : 'saved';
			this.#onSaved?.(nextStatus, points);
			return true;
		} catch {
			this.#onTransientFailure();
			return false;
		}
	}

	#onTransientFailure(): void {
		this.saveState = 'error';
		if (!this.#active || this.#transientRetries >= MAX_TRANSIENT_RETRIES) return;
		this.#transientRetries += 1;
		this.#scheduleSave();
	}

	async flush(): Promise<boolean> {
		if (this.saveState === 'conflict' || this.publicationLocked) return false;
		this.#autosaver.cancel();
		await this.#saveQueue;
		if (this.#dirty || this.#autosaver.timerPending()) return this.save();
		return this.saveState !== 'error';
	}

	markSent(): void {
		this.#autosaver.cancel();
		this.#dirty = false;
		this.conflictReason = null;
		this.saveFailure = null;
		this.rubricConflict = null;
		this.publicationReviewRequired = false;
		this.publicationLocked = false;
		this.status = 'SENT';
		this.saveState = 'saved';
		this.#onSaved?.('SENT', this.points);
	}

	async preparePublication(): Promise<boolean> {
		if (!this.canPublish || this.publicationLocked) return false;
		this.publicationLocked = true;
		this.#autosaver.cancel();
		if (this.conflictReason === 'sending') return true;
		const saved = await this.#queueSave(undefined, false, true);
		if (!saved) this.publicationLocked = false;
		return saved;
	}

	settlePublication(settlement: PublicationSettlement): void {
		if (settlement === 'recorded') {
			this.markSent();
			return;
		}
		this.publicationLocked = false;
		if (settlement === 'review-required') {
			this.publicationReviewRequired = true;
			return;
		}
		if (settlement === 'reconciliation' || settlement === 'delivery-uncertain') {
			this.#dirty = false;
			this.conflictReason = 'sending';
			this.rubricConflict = null;
			this.saveState = 'conflict';
		}
	}

	attach(): void {
		this.#autosaver.attach({
			enabled: () => this.loaded && !this.lockedByOtherGrader,
			fingerprint: () => this.#fingerprint(),
			onChange: () => untrack(() => this.markDirty())
		});
	}

	dispose(): void {
		this.#active = false;
		this.#autosaver.cancel();
	}

	#fingerprint(): string {
		const annotations = mapNonEmptyAnnotations(this.#review.doc.fileAnnotations, (annotation) => [
			annotationId(annotation),
			regionOf(annotation),
			contentMarkdown(annotation),
			annotationCategoryId(annotation),
			annotationPhraseId(annotation),
			annotationTone(annotation),
			isStaffOnly(annotation)
		]);
		return JSON.stringify([
			this.selections,
			this.generalFeedback,
			this.staffNotes,
			this.finalGrade,
			this.feedbackLanguage,
			annotations
		]);
	}
}
