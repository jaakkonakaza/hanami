import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import { newAnnotation, setContentFromMarkdown, setStaffOnly } from '$lib/annotations/annotations';
import type { Annotation } from '$lib/annotations/annotations';
import type { AnnotationTone } from '$lib/annotations/models';
import type { Rubric } from '$lib/grading/rubric-model';
import AssessmentFeedback from '$lib/grading/AssessmentFeedback.svelte';
import {
	assessmentFeedbackCalculationFor,
	assessmentFeedbackNumberLocale
} from '$lib/grading/assessment-feedback';
import { assessmentFeedbackView } from '$lib/grading/server/assessment-feedback-view.server';
import type { StoredAssessment } from '$lib/grading/assessment-schema';

const rubric: Rubric = {
	title: 'Adventure',
	type: 'points',
	aggregation: 'sum',
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Basic requirements', fi: 'Perusvaatimukset' },
			maxPoints: 20,
			phrases: [
				{
					id: 'Phrase000001',
					points: -2,
					text: { en: 'Missing quit command', fi: 'Lopetuskomento puuttuu' },
					tone: 'improve'
				},
				{
					id: 'Phrase000002',
					points: null,
					text: { en: 'Delightful room descriptions', fi: 'Mainiot huonekuvaukset' },
					tone: 'good'
				}
			]
		},
		{
			id: 'Category0002',
			title: { en: 'Code quality', fi: 'Koodin laatu' },
			maxPoints: 10,
			phrases: []
		}
	]
};

type StoredSelection = StoredAssessment['selections'][string];
type StoredItem = StoredSelection['items'][number];
type StoredItemInput = Omit<StoredItem, 'authorUserId'> & {
	authorUserId?: StoredItem['authorUserId'];
};
type StoredSelectionInput = Omit<Partial<StoredSelection>, 'items'> & {
	items?: StoredItemInput[];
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

function assessment(overrides: StoredAssessmentInput = {}): StoredAssessment {
	const {
		selections = {},
		fileAnnotations = {},
		sourceExcerpts = Object.fromEntries(
			Object.values(fileAnnotations)
				.flat()
				.map((annotation) => [
					annotation.id,
					{
						firstLine: annotation.region.startLine,
						text: 'if x < 0 && ready:',
						sourceLanguage: 'python'
					}
				])
		),
		...fields
	} = overrides;
	return {
		rubricRevision: null,
		rubricStructureHash: null,
		rubricSnapshot: null,
		submissionId: 10,
		memberIds: [12],
		selections: Object.fromEntries(
			Object.entries(selections).map(([id, selection]) => [id, storedSelection(selection)])
		),
		fileAnnotations,
		sourceExcerpts,
		generalFeedback: '',
		staffNotes: '',
		finalGrade: null,
		feedbackLanguage: 'en',
		...fields
	};
}

function annotation(
	id: string,
	line: number,
	content: string,
	tone: AnnotationTone = 'note',
	categoryId: string | null = 'Category0001'
): Annotation {
	const generatedId = id
		.replaceAll(/[^A-Za-z0-9]/g, '')
		.padEnd(12, 'x')
		.slice(0, 12);
	const value = newAnnotation(
		{ startLine: line, startColumn: 1, endLine: line, endColumn: 8 },
		{ id: generatedId, categoryId, tone }
	);
	setContentFromMarkdown(value, content);
	return value;
}

async function html(input: StoredAssessment, lang = 'en'): Promise<string> {
	return render(AssessmentFeedback, {
		props: { view: await assessmentFeedbackView(rubric, input, lang) }
	}).body;
}

describe('grading feedback', () => {
	it('renders rubric feedback, code annotations, comments, and grades', async () => {
		const output = await html(
			assessment({
				selections: {
					Category0001: {
						items: [
							{
								id: 'item-1',
								phraseId: 'Phrase000001',
								tone: 'improve',
								content: 'Game crashes on **bad input**'
							}
						],
						pointsOverride: null,
						comment: 'See notes',
						grade: null
					}
				},
				fileAnnotations: {
					'18/Hello/functions.py@77:1234': [annotation('annotation-1', 4, 'Prefer a guard clause')]
				},
				generalFeedback: 'Good effort **overall**',
				finalGrade: 25
			})
		);

		expect(output).toContain('Good effort <strong>overall</strong>');
		expect(output).toContain('Basic requirements: 18/20');
		expect(output).toContain('Game crashes on <strong>bad input</strong>');
		expect(output).toContain('functions.py:4');
		expect(output).toContain('Prefer a guard clause');
		expect(output).toContain('See notes');
		expect(output).toContain('Code quality: Not rated');
		expect(output).toContain('Total: 25/30');
		expect(output).not.toContain('text-align: center');
	});

	it('groups colors by tone and localizes headings', async () => {
		const input = assessment({
			selections: {
				Category0001: {
					items: [
						{
							id: 'item-1',
							phraseId: 'Phrase000002',
							tone: 'good',
							content: ''
						}
					],
					pointsOverride: null,
					comment: '',
					grade: null
				}
			},
			fileAnnotations: {
				'18/Hello/functions.py@77:1234': [
					annotation('improve', 4, 'Missing quit command', 'improve'),
					annotation('info', 2, 'Useful context', 'info')
				]
			}
		});
		const output = await html(input, 'fi');

		expect(output).toContain('Hyvää');
		expect(output).toContain('Tiedoksi');
		expect(output).toContain('Kehitettävää');
		expect(output).toContain('#15803d');
		expect(output).toContain('#0f766e');
		expect(output).toContain('#b91c1c');
		expect(output.indexOf('functions.py:2')).toBeLessThan(output.indexOf('functions.py:4'));
	});

	it('decodes nested filenames from canonical file keys', async () => {
		const view = await assessmentFeedbackView(
			rubric,
			assessment({
				fileAnnotations: {
					'18/Hello/src%2Fincident%2Freport.py@77:1234': [
						annotation('nested-path', 27, 'Stable ordering')
					]
				}
			}),
			'en'
		);

		expect(view.categories[0].groups[0].items[0].code?.filename).toBe('src/incident/report.py');
	});

	it('resolves phrase fallbacks within their category', async () => {
		const duplicatePhraseRubric: Rubric = {
			title: 'Duplicate phrase ids',
			type: 'points',
			aggregation: 'sum',
			categories: [
				{
					id: 'first',
					title: { en: 'First' },
					maxPoints: 1,
					phrases: [{ id: 'shared', points: null, text: { en: 'First phrase' }, tone: 'note' }]
				},
				{
					id: 'second',
					title: { en: 'Second' },
					maxPoints: 1,
					phrases: [{ id: 'shared', points: null, text: { en: 'Second phrase' }, tone: 'note' }]
				}
			]
		};
		const input = assessment({
			selections: Object.fromEntries(
				duplicatePhraseRubric.categories.map((category) => [
					category.id,
					{
						items: [{ id: category.id, phraseId: 'shared', tone: 'note', content: '' }],
						pointsOverride: null,
						comment: '',
						grade: null
					}
				])
			)
		});
		const view = await assessmentFeedbackView(duplicatePhraseRubric, input, 'en');

		expect(view.categories[0].groups[0].items[0].contentHtml).toContain('First phrase');
		expect(view.categories[1].groups[0].items[0].contentHtml).toContain('Second phrase');
	});

	it.each([
		['fi', 'Perusvaatimukset', 'Yhteensä'],
		['sv', 'Basic requirements', 'Total']
	])('formats scores using the %s feedback language', async (lang, categoryTitle, totalHeading) => {
		const output = await html(
			assessment({
				selections: {
					Category0001: {
						items: [],
						pointsOverride: 1.5,
						comment: '',
						grade: null
					}
				},
				finalGrade: 1.5
			}),
			lang
		);

		const formattedPoints = new Intl.NumberFormat(lang).format(1.5);
		expect(output).toContain(`${categoryTitle}: ${formattedPoints}/20`);
		expect(output).toContain(`${totalHeading}: ${formattedPoints}/30`);
	});

	it('falls back safely for unsupported course language slugs', () => {
		expect(assessmentFeedbackNumberLocale('sv')).toBe('sv');
		expect(assessmentFeedbackNumberLocale('estonian')).toBe('en');
		expect(assessmentFeedbackNumberLocale('notavalidlanguage')).toBe('en');
	});

	it('explains normalized scores using the value before final rounding', () => {
		expect(assessmentFeedbackCalculationFor('average', 'en', 100, 69, false, 68.5)).toBe(
			'68.5% equal average = 69 / 100.'
		);
	});

	it('keeps highlighted syntax readable and escapes source text', async () => {
		const value = annotation('syntax', 4, 'Guard this', 'improve');
		const output = await html(
			assessment({
				fileAnnotations: { '18/Hello/functions.py@77:1234': [value] },
				sourceExcerpts: {
					[value.id]: {
						firstLine: 4,
						text: 'if x < 0 && ready:',
						sourceLanguage: 'python'
					}
				}
			})
		);

		expect(output).toContain('data-static-code');
		expect(output).toContain('[data-code-theme="github-light"]');
		expect(output).toContain('[data-code-theme="catppuccin-mocha"]');
		expect(output).toContain('background-color:');
		expect(output).toContain('&lt;');
		expect(output).toContain('&amp;&amp;');
		expect(output).not.toContain('< 0 && ready:');
	});

	it('hides blank and staff-only annotations', async () => {
		const visible = annotation('visible', 2, 'Student feedback');
		const blank = annotation('blank', 3, '   ');
		const staff = annotation('staff', 4, 'Internal note');
		setStaffOnly(staff, true);
		const output = await html(
			assessment({
				fileAnnotations: { '18/Hello/functions.py@77:1234': [staff, blank, visible] }
			})
		);

		expect(output).toContain('Student feedback');
		expect(output).not.toContain('Internal note');
		expect(output).not.toContain('functions.py:3');
	});

	it('escapes authored HTML and unsafe links', async () => {
		const output = await html(
			assessment({
				generalFeedback:
					'Nice <script>alert(1)</script> [guide](https://aalto.fi) [bad](javascript:alert(1))'
			})
		);

		expect(output).not.toContain('<script>');
		expect(output).not.toContain('javascript:');
		expect(output).toContain('href="https://aalto.fi"');
	});

	it('syntax highlights fenced code in authored feedback', async () => {
		const output = await html(
			assessment({ generalFeedback: '```python\ndef greet(name):\n    return name\n```' })
		);

		expect(output).toContain('data-static-code');
		expect(output).toContain('def');
		expect(output).toMatch(/#ab5959/i);
	});

	it('does not use one-sided borders', async () => {
		const output = await html(
			assessment({
				fileAnnotations: {
					'18/Hello/functions.py@77:1234': [annotation('annotation-1', 4, 'Feedback')]
				}
			})
		);

		expect(output).not.toContain('border-left');
	});

	it('renders categories and feedback items without card borders', async () => {
		const output = await html(
			assessment({
				fileAnnotations: {
					'18/Hello/functions.py@77:1234': [annotation('annotation-1', 4, 'Feedback')]
				}
			})
		);

		expect(output).not.toMatch(/<section[^>]+(?:border|background)/);
		expect(output).not.toMatch(/<li[^>]+border:/);
		expect(output).not.toContain('padding: 14px; border-radius');
		expect(output).not.toContain('padding: 12px; border:');
	});

	it('renders the selected matrix snapshot and total without the internal calculation', async () => {
		const matrix: Rubric = {
			title: 'Analytic',
			type: 'matrix',
			aggregation: 'sum',
			columns: [{ id: 'meets', title: { en: 'Meets', fi: 'Tavoitteen mukainen' }, fraction: 75 }],
			categories: [
				{
					id: 'Category0002',
					title: { en: 'Quality', fi: 'Laatu' },
					maxPoints: 4,
					levels: [
						{
							id: 'quality-meets',
							columnId: 'meets',
							descriptor: { en: 'Clear and cohesive', fi: 'Selkeä ja yhtenäinen' }
						}
					],
					phrases: []
				}
			]
		};
		const view = await assessmentFeedbackView(
			matrix,
			assessment({
				selections: {
					Category0002: {
						items: [],
						pointsOverride: null,
						comment: '',
						ratingId: 'quality-meets',
						rating: {
							title: { en: 'Meets', fi: 'Tavoitteen mukainen' },
							descriptor: { en: 'Original descriptor', fi: 'Alkuperäinen kuvaus' },
							points: 3,
							maxPoints: 4
						}
					}
				}
			}),
			'fi'
		);
		const output = render(AssessmentFeedback, { props: { view } }).body;

		expect(output).toContain('Tavoitteen mukainen');
		expect(output).toContain('Alkuperäinen kuvaus');
		expect(output).toContain('3/4');
		expect(output).not.toContain('Kategorioiden pisteiden summa');
	});
});
