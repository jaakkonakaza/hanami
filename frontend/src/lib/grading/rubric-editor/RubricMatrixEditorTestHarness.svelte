<script module lang="ts">
	import type { LocalizedText, Rubric, RubricColumn } from '$lib/grading/rubric-model';

	const FIXTURE_COLUMNS: RubricColumn[] = [
		{ id: 'not-yet', title: { en: 'Not yet', fi: 'Ei vielä' }, fraction: 0 },
		{ id: 'developing', title: { en: 'Developing', fi: 'Kehittyvä' }, fraction: 40 },
		{ id: 'meets', title: { en: 'Meets', fi: 'Tavoitteen mukainen' }, fraction: 80 },
		{ id: 'exceeds', title: { en: 'Exceeds', fi: 'Ylittää tavoitteen' }, fraction: 100 }
	];

	export function wordyColumns(): RubricColumn[] {
		return [
			{
				id: 'not-yet',
				title: { en: 'Not yet demonstrated', fi: 'Ei vielä osoitettu' },
				fraction: 0
			},
			{
				id: 'developing',
				title: { en: 'Developing with guidance', fi: 'Kehittyy ohjatusti' },
				fraction: 40
			},
			{
				id: 'meets',
				title: { en: 'Meets the shared expectation', fi: 'Vastaa yhteistä tavoitetta' },
				fraction: 80
			},
			{
				id: 'exceeds',
				title: { en: 'Consistently exceeds the expectation', fi: 'Ylittää tavoitteen jatkuvasti' },
				fraction: 100
			}
		];
	}

	const FIXTURE_CRITERIA: { id: string; title: LocalizedText; maxPoints: number }[] = [
		{ id: 'correctness', title: { en: 'Correctness', fi: 'Oikeellisuus' }, maxPoints: 20 },
		{ id: 'design', title: { en: 'Design', fi: 'Suunnittelu' }, maxPoints: 10 },
		{ id: 'communication', title: { en: 'Communication', fi: 'Viestintä' }, maxPoints: 10 }
	];

	const FIXTURE_DESCRIPTORS: Record<string, LocalizedText[]> = {
		correctness: [
			{ en: 'The required workflow does not run.', fi: 'Vaadittu työnkulku ei toimi.' },
			{
				en: 'Core cases work, but common inputs fail.',
				fi: 'Ydintapaukset toimivat, mutta tavalliset syötteet kaatuvat.'
			},
			{ en: 'The workflow runs with minor gaps.', fi: 'Työnkulku toimii pienin puuttein.' },
			{ en: 'Edge cases and failures are handled.', fi: 'Reunatapaukset ja virheet on käsitelty.' }
		],
		design: [
			{
				en: 'One function carries the whole solution.',
				fi: 'Koko ratkaisu on yhdessä funktiossa.'
			},
			{
				en: 'Some parts are separated, but coupling remains.',
				fi: 'Osa vastuista on erotettu, mutta kytkentää jää.'
			},
			{
				en: 'Responsibilities are clear and consistent.',
				fi: 'Vastuut ovat selkeitä ja johdonmukaisia.'
			},
			{
				en: 'The structure is cohesive and easy to extend.',
				fi: 'Rakenne on eheä ja helppo laajentaa.'
			}
		],
		communication: [
			{
				en: 'Names and comments hide the intent.',
				fi: 'Nimet ja kommentit peittävät tarkoituksen.'
			},
			{ en: 'The intent is visible in places.', fi: 'Tarkoitus näkyy paikoin.' },
			{
				en: 'Names and comments explain the solution.',
				fi: 'Nimet ja kommentit selittävät ratkaisun.'
			},
			{ en: 'Trade-offs are documented as well.', fi: 'Myös kompromissit on dokumentoitu.' }
		]
	};

	/** The shared matrix fixture behind this component's stories and browser tests. */
	export function matrixFixture(columns: RubricColumn[] = FIXTURE_COLUMNS): Rubric {
		return {
			title: 'Graph algorithms',
			type: 'matrix',
			aggregation: 'sum',
			columns: columns.map((column) => ({ ...column, title: { ...column.title } })),
			categories: FIXTURE_CRITERIA.map((criterion) => ({
				id: criterion.id,
				title: { ...criterion.title },
				maxPoints: criterion.maxPoints,
				gradeScale: null,
				phrases: [],
				levels: columns.map((column, columnIndex) => ({
					id: `${criterion.id}-${column.id}`,
					columnId: column.id,
					descriptor: { ...FIXTURE_DESCRIPTORS[criterion.id][columnIndex] }
				}))
			}))
		};
	}
</script>

<script lang="ts">
	import { untrack } from 'svelte';
	import { provideViewport, type ViewportHint } from '$lib/workspace/viewport.svelte';
	import RubricMatrixEditor from './RubricMatrixEditor.svelte';
	import { editableRubric, rubricEditorValidation } from './rubric-editor';
	import { RubricEditorState } from './rubric-editor-state.svelte';

	let {
		rubric = matrixFixture(),
		languages = ['en', 'fi'],
		isTeacher = true,
		viewportHint = 'wide'
	}: {
		rubric?: Rubric;
		languages?: string[];
		isTeacher?: boolean;
		/** Stands in for the shell, so a server render picks a branch the way a real request does. */
		viewportHint?: ViewportHint;
	} = $props();

	provideViewport(untrack(() => viewportHint));
	const initialLanguages = untrack(() => languages);
	const editor = new RubricEditorState(
		editableRubric(
			untrack(() => rubric),
			initialLanguages,
			false
		),
		initialLanguages
	);
	const validation = $derived(rubricEditorValidation(editor.rubric));
</script>

<RubricMatrixEditor
	rubric={editor.rubric}
	language={editor.activeLanguage}
	{isTeacher}
	{validation}
	onaddcolumn={() => editor.addMatrixColumn()}
	onremovecolumn={(columnId) => editor.removeMatrixColumn(columnId)}
	onmovecolumn={(index, offset) => editor.moveMatrixColumn(index, offset)}
	onaddcategory={() => editor.addCategory()}
	onremovecategory={(index) => editor.removeCategory(index)}
	onmovecategory={(index, offset) => editor.moveCategory(index, offset)}
	onaddphrase={(category) => editor.addPhrase(category)}
	onmovephrase={(category, index, offset) => editor.movePhrase(category, index, offset)}
	onremovephrase={(category, index) => editor.removePhrase(category, index)}
/>
