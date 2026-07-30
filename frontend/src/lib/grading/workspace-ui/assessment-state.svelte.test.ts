import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
	annotationId,
	categoryId,
	contentHtml,
	contentMarkdown,
	isStaffOnly,
	newAnnotation,
	setCategoryId,
	setContentFromMarkdown,
	setPhraseId,
	type Annotation
} from '$lib/annotations/annotations';
import { ReviewState } from '$lib/review/review-state.svelte';
import type { LoadedFile } from '$lib/review/review-files';
import type { Rubric } from '$lib/grading/rubric-model';
import { AssessmentState, type SaveAssessmentFn } from './assessment-state.svelte';
import type { AssessmentRow, StoredAssessment } from '$lib/grading/assessment-schema';
import type { SaveAssessmentResult } from '$lib/grading/assessment-save';

/**
 * Two points categories, not one grade-scale and one points category: a rubric's categories must
 * all share its type, so the "whole assessment" tests below (autosave, publication, rebase
 * bookkeeping) exercise two independently completable categories of the same method. The tests that
 * genuinely need grade-scale mechanics build their own dedicated scale rubric instead.
 */
const rubric = (): Rubric => ({
	title: 'Text adventure',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Basic requirements', fi: 'Perusvaatimukset' },
			maxPoints: 200,
			phrases: [],
			gradeScale: null
		},
		{
			id: 'Category0002',
			title: { en: 'Code quality', fi: 'Koodin laatu' },
			maxPoints: 10,
			phrases: [{ id: 'Phrase000001', points: -2, text: { en: 'Naming', fi: 'Nimeäminen' } }]
		}
	]
});

const rubricSnapshot = (value: Rubric) => ({
	title: value.title,
	type: value.type,
	aggregation: value.aggregation,
	outputMaxPoints: value.outputMaxPoints ?? null,
	columns: value.columns ?? [],
	categories: value.categories.map((category) => ({
		...category,
		levels: category.levels ?? []
	}))
});

/** A single grade-scale category, for the tests that exercise real gradeScale rebase mechanics. */
const scaleRubric = (): Rubric => ({
	title: 'Text adventure (scale)',
	type: 'scale',
	aggregation: 'average',
	outputMaxPoints: 200,
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Basic requirements', fi: 'Perusvaatimukset' },
			maxPoints: 0,
			phrases: [],
			gradeScale: { max: 200, step: 10 }
		}
	]
});

const pinnedKey = '2/rubyric/Terminal.scala@100:501';
const assessmentRevision = (value: number): string =>
	`00000000-0000-4000-8000-${String(value).padStart(12, '0')}`;

const makeReview = () =>
	new ReviewState({
		courseId: 1,
		studentId: '12',
		lang: 'en',
		document: {
			studentId: '12',
			title: '',
			blocks: [],
			fileAnnotations: {}
		},
		documentId: 'inMemory',
		openSource: 'keys',
		loadFiles: vi.fn(async () => []),
		saveDocument: vi.fn(async () => ({
			success: true,
			documentId: 'inMemory'
		}))
	});

const makeState = (
	review: ReviewState,
	save: SaveAssessmentFn,
	onSaved?: (status: 'DRAFT' | 'READY' | 'SENT', points: number | null) => void
) =>
	new AssessmentState({
		courseId: 1,
		exerciseId: 100,
		studentId: 12,
		submissionId: 501,
		memberIds: [12],
		rubric: rubric(),
		rubricRevision: 7,
		initialFeedbackLanguage: 'en',
		feedbackLanguages: ['en', 'fi'],
		review,
		onSaved,
		save
	});

const storedAnnotation = (opts: { content?: string; staffOnly?: boolean } = {}): Annotation => {
	const annotation = newAnnotation(
		{ startLine: 3, startColumn: 1, endLine: 3, endColumn: 11 },
		{ id: 'Annotation01', staffOnly: opts.staffOnly }
	);
	setContentFromMarkdown(annotation, opts.content ?? 'Trim the codes');
	return annotation;
};

const loadedTerminalScala = (lines: string[]): LoadedFile => ({
	kind: 'code',
	key: pinnedKey,
	ref: {
		weekId: 2,
		module: 'rubyric',
		filename: 'Terminal.scala',
		exerciseId: 100,
		submissionId: 501
	},
	filename: 'Terminal.scala',
	submissionTime: null,
	grade: 8,
	maxPoints: 10,
	submissionHtmlUrl: '',
	submissionTags: [],
	code: {
		paletteId: 'test',
		palette: [],
		lines: lines.map((text, index) => ({
			line: index + 1,
			isTemplate: false,
			tokens: [{ text, style: 0 }]
		}))
	},
	unchangedLines: [],
	matchesTemplate: false
});

type StoredSelection = StoredAssessment['selections'][string];
type StoredItem = StoredSelection['items'][number];
type StoredSelectionInput = Omit<Partial<StoredSelection>, 'items'> & {
	items?: (Omit<StoredItem, 'authorUserId'> & {
		authorUserId?: StoredItem['authorUserId'];
	})[];
};
type StoredAssessmentInput = Omit<Partial<StoredAssessment>, 'selections'> & {
	selections?: Record<string, StoredSelectionInput>;
};

function storedSelection(input: StoredSelectionInput): StoredSelection {
	return {
		items: (input.items ?? []).map((item) => ({ authorUserId: null, ...item })),
		pointsOverride: input.pointsOverride ?? null,
		comment: input.comment ?? '',
		grade: input.grade ?? null,
		ratingId: input.ratingId ?? null,
		rating: input.rating ?? null,
		reviewed: input.reviewed ?? false
	};
}

const row = (input: StoredAssessmentInput): AssessmentRow => {
	const { selections = {}, ...assessment } = input;
	return {
		exerciseId: 100,
		studentId: 12,
		assessment: {
			rubricRevision: null,
			rubricStructureHash: null,
			rubricSnapshot: null,
			submissionId: 501,
			memberIds: [12],
			selections: Object.fromEntries(
				Object.entries(selections).map(([id, selection]) => [id, storedSelection(selection)])
			),
			fileAnnotations: {},
			sourceExcerpts: {},
			generalFeedback: '',
			staffNotes: '',
			finalGrade: null,
			feedbackLanguage: 'en',
			...assessment
		},
		status: 'DRAFT',
		graderUserId: 7,
		sentAtMillis: null,
		sentByUserId: null,
		revision: assessmentRevision(0)
	};
};

beforeEach(() => {
	vi.useFakeTimers();
});

afterEach(() => {
	vi.useRealTimers();
});

describe('seed', () => {
	it('seeds every category with a selection and keeps stored picks', () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(
			row({
				selections: {
					Category0001: { items: [], pointsOverride: 150, comment: '', grade: null }
				},
				finalGrade: 180
			})
		);
		expect(state.selections.Category0001.pointsOverride).toBe(150);
		expect(state.selections.Category0002).toMatchObject({
			items: [],
			pointsOverride: null
		});
		expect(state.finalGrade).toBe(180);
		expect(state.points).toBe(180);
		expect(state.loaded).toBe(true);
	});

	it('drops scoring fields that do not belong to the current category method', () => {
		const buildState = (categoryRubric: Rubric) =>
			new AssessmentState({
				courseId: 1,
				exerciseId: 100,
				studentId: 12,
				submissionId: 501,
				memberIds: [12],
				rubric: categoryRubric,
				rubricRevision: 8,
				initialFeedbackLanguage: 'en',
				feedbackLanguages: ['en'],
				review: makeReview(),
				save: vi.fn<SaveAssessmentFn>(async () => ({
					success: true,
					revision: assessmentRevision(1)
				}))
			});

		// Matrix: only the achievement level survives; a stray grade or override is dropped.
		const matrixState = buildState({
			title: 'Matrix',
			type: 'matrix',
			aggregation: 'sum',
			columns: [{ id: 'meets', title: { en: 'Meets' }, fraction: 100 }],
			categories: [
				{
					id: 'Category0001',
					title: { en: 'Basic' },
					maxPoints: 4,
					phrases: [],
					gradeScale: null,
					levels: [
						{
							id: 'basic-meets',
							columnId: 'meets',
							descriptor: { en: 'Meets' }
						}
					]
				}
			]
		});
		matrixState.seed(
			row({
				selections: {
					Category0001: {
						items: [],
						pointsOverride: null,
						comment: '',
						grade: 4,
						ratingId: 'removed-level'
					}
				}
			})
		);
		expect(matrixState.selections.Category0001.grade).toBeNull();
		expect(matrixState.selections.Category0001.ratingId).toBeNull();
		expect(matrixState.complete).toBe(false);

		// Scale: the grade survives, but a stray points override is dropped.
		const scaleState = buildState({
			title: 'Scale',
			type: 'scale',
			aggregation: 'average',
			outputMaxPoints: 200,
			categories: [
				{
					id: 'Category0001',
					title: { en: 'Basic' },
					maxPoints: 0,
					phrases: [],
					gradeScale: { max: 200, step: 10 }
				}
			]
		});
		scaleState.seed(
			row({
				selections: {
					Category0001: { items: [], pointsOverride: 50, comment: '', grade: 100 }
				}
			})
		);
		expect(scaleState.selections.Category0001.grade).toBe(100);
		expect(scaleState.selections.Category0001.pointsOverride).toBeNull();

		// Points: the override survives, but a stray grade or achievement level is dropped.
		const pointsState = buildState({
			title: 'Points',
			type: 'points',
			aggregation: 'sum',
			categories: [
				{
					id: 'Category0001',
					title: { en: 'Basic' },
					maxPoints: 10,
					gradeScale: null,
					phrases: [{ id: 'Phrase000001', points: -2, text: { en: 'Naming' } }]
				}
			]
		});
		pointsState.seed(
			row({
				selections: {
					Category0001: {
						items: [],
						pointsOverride: 5,
						comment: '',
						grade: 4,
						ratingId: 'stale-level'
					}
				}
			})
		);
		expect(pointsState.selections.Category0001.grade).toBeNull();
		expect(pointsState.selections.Category0001.ratingId).toBeNull();
		expect(pointsState.selections.Category0001.pointsOverride).toBe(5);
	});
});

describe('input', () => {
	it('passes review annotations through keyed by fileKey, dropping empties', () => {
		const review = makeReview();
		const state = makeState(
			review,
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(null);
		review.doc.fileAnnotations[pinnedKey] = [
			newAnnotation(
				{ startLine: 3, startColumn: 1, endLine: 3, endColumn: 11 },
				{
					id: 'Annotation01',
					contentHtml: '<p>Trim the codes</p>',
					categoryId: 'Category0002',
					staffOnly: true
				}
			),
			newAnnotation(
				{ startLine: 5, startColumn: 1, endLine: 5, endColumn: 3 },
				{ id: 'EmptyAnnot01', contentHtml: '<p></p>' }
			)
		];
		const input = state.input();
		expect(input.rubricRevision).toBe(7);
		expect(input.fileAnnotations[pinnedKey]).toHaveLength(1);
		expect(input.fileAnnotations[pinnedKey][0]).toEqual(review.doc.fileAnnotations[pinnedKey][0]);
		const result = input.fileAnnotations[pinnedKey][0] as Annotation;
		expect(annotationId(result)).toBe('Annotation01');
		expect(contentMarkdown(result)).toBe('Trim the codes');
		expect(categoryId(result)).toBe('Category0002');
		expect(isStaffOnly(result)).toBe(true);
		expect(input.sourceExcerpts).toEqual({});
	});

	it('submits only whole-number overrides and final grades accepted by the backend', () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(null);
		state.selections.Category0002.pointsOverride = 4.4;
		state.finalGrade = 17.5;

		expect(state.input()).toMatchObject({
			selections: {
				Category0002: { pointsOverride: 4 }
			},
			finalGrade: 18
		});
	});

	it('submits only whole-number grades accepted by the backend', () => {
		// A raw `grade` selection is only reachable on a scale category: points categories never
		// carry one past seed()'s normalizer (see the normalizer test above).
		const state = new AssessmentState({
			courseId: 1,
			exerciseId: 100,
			studentId: 12,
			submissionId: 501,
			memberIds: [12],
			rubric: scaleRubric(),
			rubricRevision: 7,
			initialFeedbackLanguage: 'en',
			feedbackLanguages: ['en'],
			review: makeReview(),
			save: vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		});
		state.seed(null);
		state.selections.Category0001.grade = 12.6;

		expect(state.input()).toMatchObject({
			selections: { Category0001: { grade: 13 } }
		});
	});

	it('owns the publication language and restores the persisted choice', () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(row({ feedbackLanguage: 'fi' }));

		expect(state.feedbackLanguage).toBe('fi');
		expect(state.input().feedbackLanguage).toBe('fi');

		state.feedbackLanguage = 'en';
		expect(state.input().feedbackLanguage).toBe('en');
	});

	it('keeps the resolved fallback when a draft language is no longer available', () => {
		const state = new AssessmentState({
			courseId: 1,
			exerciseId: 100,
			studentId: 12,
			submissionId: 501,
			memberIds: [12],
			rubric: rubric(),
			rubricRevision: 7,
			initialFeedbackLanguage: 'en',
			feedbackLanguages: ['en'],
			review: makeReview(),
			save: vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		});

		state.seed(row({ feedbackLanguage: 'fi' }));

		expect(state.feedbackLanguage).toBe('en');
		expect(state.input().feedbackLanguage).toBe('en');
	});

	it('adopts the current revision when only rubric text changed', () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(
			row({
				rubricRevision: 3,
				rubricStructureHash: 'stored-structure',
				rubricSnapshot: rubricSnapshot({
					...rubric(),
					title: 'Old title',
					categories: rubric().categories.map((category) => ({
						...category,
						title: { en: `Old ${category.id}` }
					}))
				})
			})
		);

		expect(state.saveState).not.toBe('conflict');
		expect(state.input().rubricRevision).toBe(7);
		expect(state.input()).not.toHaveProperty('rubricStructureHash');
	});

	it('requires an explicit rebase and preserves compatible feedback after structural changes', async () => {
		const oldRubric: Rubric = {
			...rubric(),
			categories: [
				rubric().categories[0],
				{
					...rubric().categories[1],
					phrases: [{ id: 'Phrase000099', points: -1, text: { en: 'Old phrase' } }]
				},
				{
					id: 'Category0003',
					title: { en: 'Removed category' },
					maxPoints: 5,
					phrases: []
				}
			]
		};
		const removedAnnotation = storedAnnotation({
			content: 'Keep this annotation'
		});
		setCategoryId(removedAnnotation, 'Category0003');
		const detachedAnnotation = storedAnnotation({
			content: 'Keep this linked annotation'
		});
		setCategoryId(detachedAnnotation, 'Category0002');
		setPhraseId(detachedAnnotation, 'Phrase000099');
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(41)
		}));
		const state = makeState(makeReview(), save);
		state.seed(
			row({
				rubricRevision: 3,
				rubricStructureHash: 'old-structure',
				rubricSnapshot: rubricSnapshot(oldRubric),
				selections: {
					Category0001: { items: [], pointsOverride: 250, comment: '', grade: null },
					Category0002: {
						items: [
							{
								id: 'linked',
								phraseId: 'Phrase000099',
								tone: 'note',
								content: 'Keep this feedback'
							}
						],
						pointsOverride: null,
						comment: ''
					},
					Category0003: {
						items: [],
						pointsOverride: 3,
						comment: 'Removed category feedback'
					}
				},
				fileAnnotations: {
					[pinnedKey]: [removedAnnotation, detachedAnnotation]
				},
				finalGrade: 250
			})
		);

		expect(state.saveState).toBe('conflict');
		expect(state.readonly).toBe(true);
		expect(state.rubricConflict).toMatchObject({
			kind: 'draft-outdated',
			previousRevision: 3,
			currentRevision: 7,
			removedCategories: [{ en: 'Removed category' }],
			detachedPhraseCount: 2,
			uncategorizedAnnotationCount: 1,
			clearedScoreCount: 2
		});

		expect(await state.acknowledgeRubricRevision()).toBe(true);
		expect(save).toHaveBeenCalledOnce();
		expect(save.mock.calls[0][0]).toMatchObject({
			status: 'DRAFT',
			acknowledgeRubricRevision: true,
			assessment: {
				rubricRevision: 7,
				selections: {
					Category0001: { pointsOverride: null },
					Category0002: {
						items: [{ id: 'linked', phraseId: null, content: 'Keep this feedback' }]
					}
				},
				finalGrade: null
			}
		});
		const annotations = save.mock.calls[0][0].assessment.fileAnnotations[pinnedKey];
		expect(categoryId(annotations[0] as Annotation)).toBeNull();
		expect(categoryId(annotations[1] as Annotation)).toBe('Category0002');
		expect(state.rubricConflict).toBeNull();
		expect(state.status).toBe('DRAFT');
	});

	it('clears a stored grade the new scale cannot express, not only an out-of-range one', async () => {
		const currentRubric = scaleRubric();
		const oldRubric: Rubric = {
			...currentRubric,
			categories: [{ ...currentRubric.categories[0], gradeScale: { max: 200, step: 5 } }]
		};
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(41)
		}));
		const state = new AssessmentState({
			courseId: 1,
			exerciseId: 100,
			studentId: 12,
			submissionId: 501,
			memberIds: [12],
			rubric: currentRubric,
			rubricRevision: 7,
			initialFeedbackLanguage: 'en',
			feedbackLanguages: ['en'],
			review: makeReview(),
			save
		});
		state.seed(
			row({
				rubricRevision: 3,
				rubricStructureHash: 'old-structure',
				rubricSnapshot: rubricSnapshot(oldRubric),
				// 45 sits inside the new maximum but off its step grid, so the backend refuses it.
				selections: {
					Category0001: { items: [], pointsOverride: null, comment: '', grade: 45 }
				}
			})
		);

		expect(state.rubricConflict).toMatchObject({
			kind: 'draft-outdated',
			clearedScoreCount: 1
		});

		expect(await state.acknowledgeRubricRevision()).toBe(true);
		expect(save.mock.calls[0][0]).toMatchObject({
			assessment: { selections: { Category0001: { grade: null } } }
		});
	});

	it('accounts for a points override cleared when a category changes to a grade scale', async () => {
		const currentRubric = scaleRubric();
		const oldRubric: Rubric = {
			title: currentRubric.title,
			type: 'points',
			aggregation: 'sum',
			categories: [{ ...currentRubric.categories[0], gradeScale: null, maxPoints: 5 }]
		};
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(41)
		}));
		const state = new AssessmentState({
			courseId: 1,
			exerciseId: 100,
			studentId: 12,
			submissionId: 501,
			memberIds: [12],
			rubric: currentRubric,
			rubricRevision: 7,
			initialFeedbackLanguage: 'en',
			feedbackLanguages: ['en'],
			review: makeReview(),
			save
		});
		state.seed(
			row({
				rubricRevision: 3,
				rubricStructureHash: 'old-structure',
				rubricSnapshot: rubricSnapshot(oldRubric),
				selections: {
					Category0001: { items: [], pointsOverride: 3, comment: '', grade: null }
				}
			})
		);

		expect(state.rubricConflict).toMatchObject({
			kind: 'draft-outdated',
			clearedScoreCount: 1
		});
		expect(await state.acknowledgeRubricRevision()).toBe(true);
		expect(save.mock.calls[0][0]).toMatchObject({
			assessment: { selections: { Category0001: { pointsOverride: null } } }
		});
	});

	it('refreshes the raw source excerpt from the loaded file cache', () => {
		const review = makeReview();
		const state = makeState(
			review,
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(
			row({
				fileAnnotations: {
					[pinnedKey]: [storedAnnotation()]
				},
				sourceExcerpts: {
					Annotation01: { firstLine: 3, text: 'stale clip' }
				}
			})
		);
		review.cache.set(
			pinnedKey,
			loadedTerminalScala(['object Terminal {', '  val rows = 24', '  val cols = 80'])
		);
		const input = state.input();
		expect(input.sourceExcerpts.Annotation01).toEqual({
			firstLine: 1,
			text: ['object Terminal {', '  val rows = 24', '  val cols = 80'].join('\n'),
			sourceLanguage: 'scala'
		});
		expect(input.fileAnnotations[pinnedKey][0]).not.toHaveProperty('properties');
		expect(review.doc.fileAnnotations[pinnedKey][0]).not.toHaveProperty('sourceExcerpt');
	});

	it('seeds annotations that arrive as state proxies', () => {
		const review = makeReview();
		const state = makeState(
			review,
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		const reactiveAnnotations = $state({ [pinnedKey]: [storedAnnotation()] });
		state.seed(
			row({
				fileAnnotations: reactiveAnnotations,
				sourceExcerpts: {
					Annotation01: { firstLine: 3, text: 'reactive clip' }
				}
			})
		);
		expect(state.input().sourceExcerpts.Annotation01).toMatchObject({ text: 'reactive clip' });
	});

	it('round-trips the annotation staff-only flag through seed and save', () => {
		const review = makeReview();
		const state = makeState(
			review,
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(
			row({
				fileAnnotations: {
					[pinnedKey]: [storedAnnotation({ staffOnly: true })]
				}
			})
		);
		expect(isStaffOnly(review.doc.fileAnnotations[pinnedKey][0])).toBe(true);
		expect(isStaffOnly(state.input().fileAnnotations[pinnedKey][0] as Annotation)).toBe(true);
	});

	it('round-trips annotation content through the markdown boundary', () => {
		const review = makeReview();
		const state = makeState(
			review,
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(
			row({
				fileAnnotations: {
					[pinnedKey]: [storedAnnotation({ content: 'Trim the **codes**' })]
				}
			})
		);
		expect(contentHtml(review.doc.fileAnnotations[pinnedKey][0])).toContain(
			'<strong>codes</strong>'
		);
		expect(contentMarkdown(state.input().fileAnnotations[pinnedKey][0] as Annotation)).toBe(
			'Trim the **codes**'
		);
	});

	it('keeps a stored excerpt when the live-file cache misses', () => {
		const review = makeReview();
		const state = makeState(
			review,
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(
			row({
				fileAnnotations: {
					[pinnedKey]: [storedAnnotation()]
				},
				sourceExcerpts: {
					Annotation01: { firstLine: 3, text: 'val title = "Signal Lost"' }
				}
			})
		);
		expect(state.input().sourceExcerpts).toEqual({
			Annotation01: { firstLine: 3, text: 'val title = "Signal Lost"' }
		});
	});

	it('keeps blank items that carry a phrase link (text emptied in the panel)', () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(null);
		state.selections.Category0002.items = [
			{ id: 'kept', phraseId: 'Phrase000001', tone: 'note', content: '' },
			{ id: 'blank', phraseId: null, tone: 'note', content: '   ' }
		];
		expect(state.input().selections.Category0002.items).toEqual([
			{ id: 'kept', phraseId: 'Phrase000001', tone: 'note', content: '' }
		]);
	});

	it('serializes formatted assessment fields to markdown', () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(null);
		state.selections.Category0002.items = [
			{
				id: 'i1',
				phraseId: 'Phrase000001',
				tone: 'note',
				content: '<p>Naming <strong>needs</strong> work</p>'
			},
			{ id: 'i2', phraseId: null, tone: 'note', content: '<p></p>' }
		];
		state.selections.Category0002.comment = '<p>Keep <em>going</em></p>';
		state.generalFeedback = '<p>Well <strong>done</strong></p>';
		const input = state.input();
		expect(input.selections.Category0002.items).toEqual([
			{
				id: 'i1',
				phraseId: 'Phrase000001',
				tone: 'note',
				content: 'Naming **needs** work'
			}
		]);
		expect(input.generalFeedback).toBe('Well **done**');
		expect(input.selections.Category0002.comment).toBe('Keep _going_');
	});
});

describe('autosave', () => {
	it('uses the persisted revision for the next save', async () => {
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockResolvedValueOnce({
				success: true,
				revision: assessmentRevision(41)
			})
			.mockResolvedValueOnce({
				success: true,
				revision: assessmentRevision(42)
			});
		const state = makeState(makeReview(), save);
		state.seed(null);

		expect(await state.save()).toBe(true);
		expect(await state.save()).toBe(true);
		expect(save.mock.calls[0][0].expectedRevision).toBeNull();
		expect(save.mock.calls[1][0].expectedRevision).toBe(assessmentRevision(41));
	});

	it('serializes overlapping saves and sends the latest state last', async () => {
		let finishFirst: ((value: SaveAssessmentResult) => void) | undefined;
		const first = new Promise<SaveAssessmentResult>((resolve) => (finishFirst = resolve));
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockReturnValueOnce(first)
			.mockResolvedValue({ success: true, revision: assessmentRevision(1) });
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.generalFeedback = '<p>First</p>';
		const draft = state.save('DRAFT');
		await vi.waitFor(() => expect(save).toHaveBeenCalledTimes(1));

		state.generalFeedback = '<p>Latest</p>';
		state.selections.Category0001.grade = 160;
		state.selections.Category0002.reviewed = true;
		const ready = state.save('READY');
		expect(save).toHaveBeenCalledTimes(1);
		finishFirst?.({ success: true, revision: assessmentRevision(1) });
		expect(await draft).toBe(true);
		expect(await ready).toBe(true);

		expect(save).toHaveBeenCalledTimes(2);
		expect(save.mock.calls[1][0]).toMatchObject({
			status: 'READY',
			assessment: { generalFeedback: 'Latest' }
		});
	});

	it('debounces markDirty into a DRAFT save and keeps READY on later autosaves', async () => {
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(1)
		}));
		const saved: Array<['DRAFT' | 'READY' | 'SENT', number | null]> = [];
		const state = makeState(makeReview(), save, (status, points) => saved.push([status, points]));
		state.seed(null);

		expect(state.points).toBeNull();
		state.markDirty();
		expect(state.saveState).toBe('unsaved');
		expect(state.contentRevision).toBe(1);
		await vi.advanceTimersByTimeAsync(1500);
		expect(save).toHaveBeenCalledTimes(1);
		expect(save.mock.calls[0][0]).toMatchObject({
			status: 'DRAFT',
			studentId: 12
		});
		expect(state.status).toBe('DRAFT');
		expect(state.saveState).toBe('saved');
		expect(state.contentRevision).toBe(1);

		state.selections.Category0001.grade = 160;
		state.selections.Category0002.reviewed = true;
		await state.save('READY');
		state.markDirty();
		await vi.advanceTimersByTimeAsync(1500);
		expect(save).toHaveBeenCalledTimes(3);
		expect(save.mock.calls[2][0]).toMatchObject({ status: 'READY' });
		expect(saved).toEqual([
			['DRAFT', null],
			['READY', 170],
			['READY', 170]
		]);
	});

	it('downgrades an incomplete READY assessment to DRAFT on autosave', async () => {
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(1)
		}));
		const state = makeState(makeReview(), save);
		state.seed({
			...row({
				selections: {
					Category0001: { items: [], pointsOverride: 160, comment: '', grade: null }
				}
			}),
			status: 'READY'
		});
		state.selections.Category0001.pointsOverride = null;

		state.markDirty();
		await vi.advanceTimersByTimeAsync(1500);

		expect(save).toHaveBeenCalledOnce();
		expect(save.mock.calls[0][0].status).toBe('DRAFT');
		expect(state.status).toBe('DRAFT');
	});

	it('cancels pending and retry saves when disposed', async () => {
		const save = vi.fn<SaveAssessmentFn>().mockRejectedValue(new Error('unavailable'));
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.markDirty();
		state.dispose();

		await vi.advanceTimersByTimeAsync(5000);
		expect(save).not.toHaveBeenCalled();

		const saving = state.save();
		expect(await saving).toBe(false);
		await vi.advanceTimersByTimeAsync(5000);
		expect(save).toHaveBeenCalledOnce();
	});

	it('never autosaves before seeding and never writes SENT assessments', async () => {
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(1)
		}));
		const state = makeState(makeReview(), save);
		state.markDirty();
		await vi.advanceTimersByTimeAsync(2000);
		expect(save).not.toHaveBeenCalled();

		state.seed({ ...row({}), status: 'SENT' });
		expect(state.readonly).toBe(true);
		state.markDirty();
		await vi.advanceTimersByTimeAsync(2000);
		expect(await state.save()).toBe(false);
		expect(save).not.toHaveBeenCalled();
	});

	it('reports save failures and recovers on the next save', async () => {
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockRejectedValueOnce(new Error('boom'))
			.mockResolvedValue({ success: true, revision: assessmentRevision(1) });
		const state = makeState(makeReview(), save);
		state.seed(null);
		expect(await state.save()).toBe(false);
		expect(state.saveState).toBe('error');
		expect(await state.save()).toBe(true);
		expect(state.saveState).toBe('saved');
	});

	it('keeps an oversized-feedback failure visible until the assessment changes', async () => {
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockResolvedValueOnce({
				success: false,
				retryable: false,
				conflictReason: null,
				failureReason: 'feedback-too-large'
			})
			.mockResolvedValueOnce({
				success: true,
				revision: assessmentRevision(1)
			});
		const state = makeState(makeReview(), save);
		state.seed(null);

		expect(await state.save()).toBe(false);
		expect(state.saveState).toBe('error');
		expect(state.saveFailure).toBe('feedback-too-large');

		state.markDirty();
		expect(state.saveFailure).toBeNull();
		expect(await state.save()).toBe(true);
		expect(state.saveState).toBe('saved');
	});

	it('flips a refused rebase to a stale workspace instead of re-offering it', async () => {
		const changedSnapshot = rubricSnapshot({
			...rubric(),
			categories: [
				...rubric().categories,
				{ id: 'extra', title: { en: 'Extra' }, maxPoints: 5, phrases: [] }
			]
		});
		const save = vi.fn<SaveAssessmentFn>().mockResolvedValue({
			success: false,
			conflictReason: 'stale-rubric',
			retryable: false
		});
		const state = makeState(makeReview(), save);
		state.seed(row({ rubricRevision: 3, rubricSnapshot: changedSnapshot }));
		expect(state.rubricConflict?.kind).toBe('draft-outdated');

		expect(await state.acknowledgeRubricRevision()).toBe(false);
		expect(save).toHaveBeenCalledOnce();
		expect(save.mock.calls[0][0]).toMatchObject({
			acknowledgeRubricRevision: true
		});
		expect(state.rubricConflict).toEqual({ kind: 'workspace-outdated' });
		expect(state.saveState).toBe('conflict');

		expect(await state.acknowledgeRubricRevision()).toBe(false);
		expect(save).toHaveBeenCalledOnce();
	});

	it('uses the current compatible rubric revision and still detects a concurrent text update', async () => {
		const save = vi.fn<SaveAssessmentFn>().mockResolvedValue({
			success: false,
			conflictReason: 'stale-rubric',
			retryable: false
		});
		const state = makeState(makeReview(), save);
		state.seed(
			row({
				rubricRevision: 3,
				rubricSnapshot: rubricSnapshot({
					...rubric(),
					title: 'Earlier wording'
				})
			})
		);

		expect(await state.save()).toBe(false);
		expect(save.mock.calls[0][0].assessment.rubricRevision).toBe(7);
		expect(state.rubricConflict).toEqual({ kind: 'workspace-outdated' });
		expect(state.saveState).toBe('conflict');
	});

	it('keeps the rebase acknowledgement through a transient retry', async () => {
		const changedSnapshot = rubricSnapshot({
			...rubric(),
			categories: [
				...rubric().categories,
				{ id: 'extra', title: { en: 'Extra' }, maxPoints: 5, phrases: [] }
			]
		});
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockResolvedValueOnce({
				success: false,
				retryable: true,
				conflictReason: null
			})
			.mockResolvedValue({
				success: true,
				revision: assessmentRevision(5),
				rubricRevision: 7
			});
		const state = makeState(makeReview(), save);
		state.seed(row({ rubricRevision: 3, rubricSnapshot: changedSnapshot }));

		expect(await state.acknowledgeRubricRevision()).toBe(false);
		await vi.advanceTimersByTimeAsync(2000);
		expect(save).toHaveBeenCalledTimes(2);
		expect(save.mock.calls[1][0]).toMatchObject({
			acknowledgeRubricRevision: true
		});
		expect(state.saveState).toBe('saved');
		expect(state.rubricConflict).toBeNull();
	});

	it('claims the echoed rubric revision on the next save', async () => {
		const save = vi.fn<SaveAssessmentFn>().mockResolvedValue({
			success: true,
			revision: assessmentRevision(1),
			rubricRevision: 9
		});
		const state = makeState(makeReview(), save);
		state.seed(row({ rubricRevision: 7 }));
		state.markDirty();
		await state.save();
		state.markDirty();
		await state.save();
		expect(save).toHaveBeenCalledTimes(2);
		expect(save.mock.calls[0][0].assessment.rubricRevision).toBe(7);
		expect(save.mock.calls[1][0].assessment.rubricRevision).toBe(9);
	});

	it('refuses to rebase while another grader holds the assessment', async () => {
		const changedSnapshot = rubricSnapshot({
			...rubric(),
			categories: [
				...rubric().categories,
				{ id: 'extra', title: { en: 'Extra' }, maxPoints: 5, phrases: [] }
			]
		});
		const save = vi.fn<SaveAssessmentFn>(async () => ({
			success: true,
			revision: assessmentRevision(1)
		}));
		const state = makeState(makeReview(), save);
		state.seed(row({ rubricRevision: 3, rubricSnapshot: changedSnapshot }), true);

		expect(await state.acknowledgeRubricRevision()).toBe(false);
		expect(save).not.toHaveBeenCalled();
	});

	it('cannot rebase a conflict found at save time, only reload', async () => {
		const save = vi.fn<SaveAssessmentFn>().mockResolvedValue({
			success: false,
			conflictReason: 'stale-rubric',
			retryable: false
		});
		const state = makeState(makeReview(), save);
		state.seed(row({ rubricRevision: 7 }));
		state.markDirty();

		expect(await state.save()).toBe(false);
		expect(state.saveState).toBe('conflict');
		expect(state.readonly).toBe(true);
		expect(state.rubricConflict).toEqual({ kind: 'workspace-outdated' });

		save.mockClear();
		expect(await state.acknowledgeRubricRevision()).toBe(false);
		expect(save).not.toHaveBeenCalled();
		expect(state.saveState).toBe('conflict');
	});

	it('keeps a revision conflict dirty without retrying', async () => {
		const save = vi.fn<SaveAssessmentFn>().mockResolvedValue({
			success: false,
			conflictReason: 'stale-assessment',
			retryable: false
		});
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.markDirty();

		expect(await state.save()).toBe(false);
		expect(state.saveState).toBe('conflict');
		expect(state.readonly).toBe(true);
		state.generalFeedback = '<p>Still stale</p>';
		state.markDirty();
		await vi.advanceTimersByTimeAsync(2000);
		expect(await state.flush()).toBe(false);
		expect(save).toHaveBeenCalledOnce();
		expect(state.saveState).toBe('conflict');
	});

	it('flushes a pending edit and reports whether it was saved', async () => {
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockResolvedValueOnce({
				success: false,
				retryable: false,
				conflictReason: null
			})
			.mockResolvedValueOnce({
				success: true,
				revision: assessmentRevision(1)
			});
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.markDirty();

		expect(await state.flush()).toBe(false);
		expect(state.saveState).toBe('error');
		expect(await state.flush()).toBe(true);
		expect(state.saveState).toBe('saved');
		expect(save).toHaveBeenCalledTimes(2);
	});

	it('waits for an in-flight save before reporting the flush result', async () => {
		let finish: ((value: SaveAssessmentResult) => void) | undefined;
		const save = vi.fn<SaveAssessmentFn>(
			() => new Promise<SaveAssessmentResult>((resolve) => (finish = resolve))
		);
		const state = makeState(makeReview(), save);
		state.seed(null);
		const saving = state.save();
		await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());

		const flushed = state.flush();
		let settled = false;
		void flushed.then(() => (settled = true));
		await Promise.resolve();
		expect(settled).toBe(false);

		finish?.({ success: true, revision: assessmentRevision(1) });
		expect(await saving).toBe(true);
		expect(await flushed).toBe(true);
	});

	it('flushes an edit made while a save is in flight', async () => {
		let finishFirst: ((value: SaveAssessmentResult) => void) | undefined;
		const first = new Promise<SaveAssessmentResult>((resolve) => (finishFirst = resolve));
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockReturnValueOnce(first)
			.mockResolvedValueOnce({
				success: true,
				revision: assessmentRevision(1)
			});
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.generalFeedback = '<p>First</p>';
		state.markDirty();
		const saving = state.save();
		await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());

		state.generalFeedback = '<p>Latest</p>';
		state.markDirty();
		const flushed = state.flush();
		finishFirst?.({ success: true, revision: assessmentRevision(41) });

		expect(await saving).toBe(true);
		expect(await flushed).toBe(true);
		expect(save).toHaveBeenCalledTimes(2);
		expect(save.mock.calls[1][0]).toMatchObject({
			expectedRevision: assessmentRevision(41),
			assessment: { generalFeedback: 'Latest' }
		});
	});
});

describe('publication lifecycle', () => {
	it('locks editing before taking the publication save snapshot', async () => {
		let finish: ((value: SaveAssessmentResult) => void) | undefined;
		const save = vi.fn<SaveAssessmentFn>(
			() => new Promise<SaveAssessmentResult>((resolve) => (finish = resolve))
		);
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.generalFeedback = '<p>Ready to publish</p>';
		state.markDirty();
		const revision = state.contentRevision;

		const prepared = state.preparePublication();
		expect(state.publicationLocked).toBe(true);
		expect(state.readonly).toBe(true);
		state.markDirty();
		expect(state.contentRevision).toBe(revision);

		await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());
		expect(save.mock.calls[0][0].assessment.generalFeedback).toBe('Ready to publish');
		finish?.({ success: true, revision: assessmentRevision(41) });

		expect(await prepared).toBe(true);
		expect(state.publicationLocked).toBe(true);
		expect(state.revision).toBe(assessmentRevision(41));
	});

	it('waits for an in-flight save and then persists edits made before publication started', async () => {
		let finishFirst: ((value: SaveAssessmentResult) => void) | undefined;
		let finishPublication: ((value: SaveAssessmentResult) => void) | undefined;
		const first = new Promise<SaveAssessmentResult>((resolve) => (finishFirst = resolve));
		const publication = new Promise<SaveAssessmentResult>(
			(resolve) => (finishPublication = resolve)
		);
		const save = vi
			.fn<SaveAssessmentFn>()
			.mockReturnValueOnce(first)
			.mockReturnValueOnce(publication);
		const state = makeState(makeReview(), save);
		state.seed(null);
		state.generalFeedback = '<p>Initial</p>';
		const saving = state.save();
		await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());

		state.generalFeedback = '<p>Latest</p>';
		state.markDirty();
		const prepared = state.preparePublication();
		expect(state.publicationLocked).toBe(true);

		finishFirst?.({ success: true, revision: assessmentRevision(41) });
		expect(await saving).toBe(true);
		await vi.waitFor(() => expect(save).toHaveBeenCalledTimes(2));
		expect(save.mock.calls[1][0]).toMatchObject({
			expectedRevision: assessmentRevision(41),
			assessment: { generalFeedback: 'Latest' }
		});
		finishPublication?.({ success: true, revision: assessmentRevision(42) });

		expect(await prepared).toBe(true);
		expect(state.revision).toBe(assessmentRevision(42));
	});

	it('reconciles recorded and uncertain publication outcomes into domain state', async () => {
		const recordedState = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		recordedState.seed(null);
		expect(await recordedState.preparePublication()).toBe(true);
		recordedState.settlePublication('recorded');
		expect(recordedState.status).toBe('SENT');
		expect(recordedState.publicationLocked).toBe(false);

		const uncertainState = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		uncertainState.seed(null);
		expect(await uncertainState.preparePublication()).toBe(true);
		uncertainState.settlePublication('delivery-uncertain');
		expect(uncertainState.saveState).toBe('conflict');
		expect(uncertainState.conflictReason).toBe('sending');
		expect(uncertainState.readonly).toBe(true);
		expect(uncertainState.canPublish).toBe(true);
	});

	it('freezes a stale publication contract until the workspace is reloaded', async () => {
		const state = makeState(
			makeReview(),
			vi.fn<SaveAssessmentFn>(async () => ({
				success: true,
				revision: assessmentRevision(1)
			}))
		);
		state.seed(null);
		expect(await state.preparePublication()).toBe(true);

		state.settlePublication('review-required');

		expect(state.publicationReviewRequired).toBe(true);
		expect(state.publicationLocked).toBe(false);
		expect(state.readonly).toBe(true);
		expect(state.canPublish).toBe(false);
	});
});
