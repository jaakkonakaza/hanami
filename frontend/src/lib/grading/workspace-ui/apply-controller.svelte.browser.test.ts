import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
	annotationId,
	categoryId,
	contentHtml,
	endLine,
	newAnnotation,
	phraseId,
	startLine
} from '$lib/annotations/annotations';
import { ReviewState } from '$lib/review/review-state.svelte';
import type { Rubric, RubricCategory } from '$lib/grading/rubric-model';
import { ApplyController, type CardApi } from './apply-controller.svelte';
import { AssessmentState } from './assessment-state.svelte';

const rubric = (): Rubric => ({
	title: 'Text adventure',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'Category0002',
			title: { en: 'Code quality', fi: 'Koodin laatu' },
			maxPoints: 10,
			phrases: [
				{
					id: 'Phrase000001',
					points: -2,
					text: { en: 'Deep nesting <FIX>', fi: 'Syvä sisäkkyys' }
				},
				{
					id: 'Phrase000002',
					points: null,
					text: { en: 'Good *naming*', fi: 'Hyvä nimeäminen' },
					tone: 'good'
				}
			]
		}
	]
});

const quality = (): RubricCategory => rubric().categories[0];
const pinnedKey = '2/rubyric/Terminal.scala@100:501';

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
		saveDocument: vi.fn(async () => ({ success: true, documentId: 'inMemory' }))
	});

const setup = (cardApi?: Partial<CardApi>) => {
	const review = makeReview();
	const astate = new AssessmentState({
		courseId: 1,
		exerciseId: 100,
		studentId: 12,
		submissionId: 501,
		memberIds: [12],
		rubric: rubric(),
		initialFeedbackLanguage: 'en',
		feedbackLanguages: ['en'],
		review,
		save: vi.fn(async () => ({
			success: true as const,
			revision: '00000000-0000-4000-8000-000000000001'
		}))
	});
	astate.seed(null);
	const api: CardApi = {
		clearSelection: vi.fn(),
		appendToAnnotation: vi.fn(() => true),
		focusAnnotation: vi.fn(),
		...cardApi
	};
	const controller = new ApplyController({ review, astate, cardApi: () => api });
	return { review, astate, controller, api };
};

beforeEach(() => {
	document.body.innerHTML = '';
	(document.activeElement as HTMLElement | null)?.blur?.();
});

describe('applyPhrase', () => {
	it('creates an annotation on the pending selection, carrying the phrase link', () => {
		const { review, controller, api } = setup();
		controller.reportSelection(pinnedKey, {
			startLine: 5,
			startColumn: 1,
			endLine: 6,
			endColumn: 13
		});
		const result = controller.applyPhrase(quality(), quality().phrases[0], 'en');

		expect(result).toMatchObject({ applied: true, kind: 'annotation', fileKey: pinnedKey });
		const annotations = review.doc.fileAnnotations[pinnedKey];
		expect(annotations).toHaveLength(1);
		expect(startLine(annotations[0])).toBe(5);
		expect(endLine(annotations[0])).toBe(6);
		expect(categoryId(annotations[0])).toBe('Category0002');
		expect(phraseId(annotations[0])).toBe('Phrase000001');
		expect(contentHtml(annotations[0])).toBe('<p>Deep nesting &lt;FIX&gt;</p>');
		expect(api.clearSelection).toHaveBeenCalled();
		expect(api.focusAnnotation).toHaveBeenCalledWith(annotationId(annotations[0]));
		expect(controller.selection).toBeNull();
	});

	it('fills the focused annotation editor instead of creating a new one', () => {
		const { review, controller, api } = setup();
		review.setAnnotationsFor(pinnedKey, [
			newAnnotation(
				{ startLine: 3, startColumn: 1, endLine: 3, endColumn: 6 },
				{
					id: 'Annotation01'
				}
			)
		]);
		const card = document.createElement('div');
		card.setAttribute('data-annotation-id', 'Annotation01');
		const editable = document.createElement('button');
		card.appendChild(editable);
		document.body.appendChild(card);
		editable.focus();

		const result = controller.applyPhrase(quality(), quality().phrases[0], 'en');
		expect(result).toMatchObject({
			applied: true,
			kind: 'annotation',
			fileKey: pinnedKey,
			id: 'Annotation01'
		});
		expect(api.appendToAnnotation).toHaveBeenCalledWith(
			'Annotation01',
			'<p>Deep nesting &lt;FIX&gt;</p>'
		);
		const annotation = review.doc.fileAnnotations[pinnedKey][0];
		expect(categoryId(annotation)).toBe('Category0002');
		expect(phraseId(annotation)).toBe('Phrase000001');
	});

	it('parks as pending when the focused annotation carries a different phrase', () => {
		const { review, astate, controller, api } = setup();
		review.setAnnotationsFor(pinnedKey, [
			newAnnotation(
				{ startLine: 3, startColumn: 1, endLine: 3, endColumn: 6 },
				{
					id: 'Annotation01',
					contentHtml: '<p>Deep nesting</p>',
					categoryId: 'Category0002',
					phraseId: 'Phrase000001'
				}
			)
		]);
		const card = document.createElement('div');
		card.setAttribute('data-annotation-id', 'Annotation01');
		const editable = document.createElement('button');
		card.appendChild(editable);
		document.body.appendChild(card);
		editable.focus();

		const result = controller.applyPhrase(quality(), quality().phrases[1], 'en');
		expect(result).toMatchObject({ applied: false, pending: true });
		expect(api.appendToAnnotation).not.toHaveBeenCalled();
		expect(phraseId(review.doc.fileAnnotations[pinnedKey][0])).toBe('Phrase000001');
		expect(astate.selections.Category0002.items).toHaveLength(0);
		expect(controller.pending?.phrase.id).toBe('Phrase000002');
	});

	it('parks as pending without a selection; the prompt confirms a general item', () => {
		const { astate, controller } = setup();
		const result = controller.applyPhrase(quality(), quality().phrases[1], 'en');

		expect(result).toMatchObject({ applied: false, pending: true });
		expect(astate.selections.Category0002.items).toHaveLength(0);

		const confirmed = controller.confirmPendingGeneral();
		expect(confirmed).toMatchObject({
			applied: true,
			kind: 'item',
			categoryId: 'Category0002'
		});
		expect(controller.pending).toBeNull();
		const items = astate.selections.Category0002.items;
		expect(items).toHaveLength(1);
		expect(items[0].phraseId).toBe('Phrase000002');
		expect(items[0].content).toBe('<p>Good *naming*</p>');
	});

	it('a pending phrase lands in the next EMPTY annotation editor, not an existing comment', () => {
		const { review, controller, api } = setup();
		controller.applyPhrase(quality(), quality().phrases[0], 'en');
		expect(controller.pending?.phrase.id).toBe('Phrase000001');

		review.setAnnotationsFor(pinnedKey, [
			newAnnotation(
				{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 5 },
				{
					id: 'WrittenNote1',
					contentHtml: '<p>Hand-written note</p>'
				}
			),
			newAnnotation(
				{ startLine: 8, startColumn: 1, endLine: 8, endColumn: 5 },
				{
					id: 'FreshAnnot01'
				}
			)
		]);
		const focusCard = (id: string) => {
			document.body.innerHTML = '';
			const card = document.createElement('div');
			card.setAttribute('data-annotation-id', id);
			const editable = document.createElement('button');
			card.appendChild(editable);
			document.body.appendChild(card);
			editable.focus();
		};

		focusCard('WrittenNote1');
		expect(controller.applyPending()).toBeNull();
		expect(controller.pending?.phrase.id).toBe('Phrase000001');
		expect(contentHtml(review.doc.fileAnnotations[pinnedKey][0])).toBe('<p>Hand-written note</p>');

		focusCard('FreshAnnot01');
		const result = controller.applyPending();
		expect(result).toMatchObject({ applied: true, kind: 'annotation', id: 'FreshAnnot01' });
		expect(controller.pending).toBeNull();
		expect(api.appendToAnnotation).toHaveBeenCalledWith(
			'FreshAnnot01',
			'<p>Deep nesting &lt;FIX&gt;</p>'
		);
		expect(phraseId(review.doc.fileAnnotations[pinnedKey][1])).toBe('Phrase000001');
	});

	it('cancelPending clears the parked phrase without side effects', () => {
		const { astate, controller } = setup();
		controller.applyPhrase(quality(), quality().phrases[1], 'en');
		expect(controller.pending).not.toBeNull();
		controller.cancelPending();
		expect(controller.pending).toBeNull();
		expect(controller.confirmPendingGeneral()).toBeNull();
		expect(astate.selections.Category0002.items).toHaveLength(0);
	});

	it('re-clicking an applied phrase returns the existing artifact, force parks again', () => {
		const { astate, controller } = setup();
		controller.applyPhrase(quality(), quality().phrases[1], 'en');
		const first = controller.confirmPendingGeneral();
		expect(first).toMatchObject({ applied: true });

		const reclick = controller.applyPhrase(quality(), quality().phrases[1], 'en');
		expect(reclick).toMatchObject({ applied: false, existing: { kind: 'item' } });
		expect(astate.selections.Category0002.items).toHaveLength(1);

		const forced = controller.applyPhrase(quality(), quality().phrases[1], 'en', { force: true });
		expect(forced).toMatchObject({ applied: false, pending: true });
		expect(controller.confirmPendingGeneral()).toMatchObject({ applied: true, kind: 'item' });
		expect(astate.selections.Category0002.items).toHaveLength(2);
	});

	it('does nothing on SENT assessments', () => {
		const { astate, controller } = setup();
		astate.markSent();
		expect(controller.applyPhrase(quality(), quality().phrases[0], 'en')).toBeNull();
		expect(controller.pending).toBeNull();
		expect(astate.selections.Category0002.items).toHaveLength(0);
	});
});

describe('derived applied state', () => {
	it('lights up from items and annotations and clears on removal', () => {
		const { review, controller } = setup();
		expect(controller.appliedPhraseIds('Category0002').size).toBe(0);

		controller.applyPhrase(quality(), quality().phrases[1], 'en');
		controller.confirmPendingGeneral();
		expect(controller.appliedPhraseIds('Category0002')).toEqual(new Set(['Phrase000002']));

		review.setAnnotationsFor(pinnedKey, [
			newAnnotation(
				{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 6 },
				{
					id: 'Annotation01',
					contentHtml: '<p>x</p>',
					categoryId: 'Category0002',
					phraseId: 'Phrase000001'
				}
			)
		]);
		expect(controller.appliedPhraseIds('Category0002')).toEqual(
			new Set(['Phrase000001', 'Phrase000002'])
		);

		controller.removeAnnotation(pinnedKey, 'Annotation01');
		const itemId = controller.findApplied('Category0002', 'Phrase000002');
		expect(itemId).toMatchObject({ kind: 'item' });
		if (itemId?.kind === 'item') controller.removeItem('Category0002', itemId.id);
		expect(controller.appliedPhraseIds('Category0002').size).toBe(0);
	});

	it('editing item text never affects the applied highlight', () => {
		const { astate, controller } = setup();
		controller.applyPhrase(quality(), quality().phrases[1], 'en');
		controller.confirmPendingGeneral();
		astate.selections.Category0002.items[0].content = 'Completely rewritten by the TA';
		expect(controller.appliedPhraseIds('Category0002')).toEqual(new Set(['Phrase000002']));
	});

	it('reportSelection keeps the newest selection and clears only its own file', () => {
		const { controller } = setup();
		const sel = { startLine: 1, startColumn: 1, endLine: 1, endColumn: 4 };
		controller.reportSelection('a', sel);
		controller.reportSelection('b', { ...sel, startLine: 2 });
		expect(controller.selection).toMatchObject({ fileKey: 'b', startLine: 2 });
		controller.reportSelection('a', null);
		expect(controller.selection).toMatchObject({ fileKey: 'b' });
		controller.reportSelection('b', null);
		expect(controller.selection).toBeNull();
	});
});
