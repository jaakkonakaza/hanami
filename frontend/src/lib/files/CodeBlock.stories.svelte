<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { annotationId, newAnnotation } from '$lib/annotations/annotations';
	import type { LineData } from '$lib/files/highlight-model';
	import CodeBlock from './CodeBlock.svelte';

	const fileKey = '1/graph/main.py@101:5002';
	const lines: LineData = {
		paletteId: 'code-block-story',
		palette: [
			{
				colorLight: '#8250df',
				colorDark: '#d2a8ff',
				colorGithubLight: '#8250df',
				colorGithubDark: '#d2a8ff',
				colorCatppuccinLatte: '#8839ef',
				colorCatppuccinMocha: '#cba6f7'
			},
			{
				colorLight: '#1f2328',
				colorDark: '#e6edf3',
				colorGithubLight: '#1f2328',
				colorGithubDark: '#e6edf3',
				colorCatppuccinLatte: '#4c4f69',
				colorCatppuccinMocha: '#cdd6f4'
			}
		],
		lines: [
			{
				line: 1,
				isTemplate: true,
				tokens: [{ text: '', style: 1 }]
			},
			{
				line: 2,
				isTemplate: true,
				tokens: [
					{ text: 'def', style: 0 },
					{ text: ' shortest_path(graph, start):', style: 1 }
				]
			},
			{
				line: 3,
				isTemplate: true,
				tokens: [{ text: '    distances = {start: 0}', style: 1 }]
			},
			{
				line: 4,
				isTemplate: true,
				tokens: [{ text: '    queue = [(0, start)]', style: 1 }]
			},
			{
				line: 5,
				isTemplate: true,
				tokens: [{ text: '    while queue:', style: 1 }]
			},
			{
				line: 6,
				isTemplate: true,
				tokens: [{ text: '        pass', style: 1 }]
			},
			{
				line: 7,
				isTemplate: true,
				tokens: [{ text: '    return distances', style: 1 }]
			},
			{
				line: 8,
				isTemplate: true,
				tokens: [{ text: '   ', style: 1 }]
			}
		]
	};

	const annotations = [
		newAnnotation(
			{ startLine: 3, startColumn: 5, endLine: 4, endColumn: 31 },
			{
				id: 'Complexity01',
				contentHtml: '<p>Good start. Explain why the priority queue preserves the invariant.</p>'
			}
		)
	];

	const { Story } = defineMeta({
		title: 'Files/Code block',
		component: CodeBlock,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Syntax and template lines" asChild>
	<div class="w-[52rem] max-w-[94vw] overflow-hidden rounded-xl border border-surface-300-700">
		<CodeBlock {lines} annotations={[]} {fileKey} annotatable={false} />
	</div>
</Story>

<Story name="Expanded template lines" asChild>
	<div class="w-[52rem] max-w-[94vw] overflow-hidden rounded-xl border border-surface-300-700">
		<CodeBlock
			{lines}
			annotations={[]}
			{fileKey}
			annotatable={false}
			collapseTemplateBlocks={false}
		/>
	</div>
</Story>

<Story name="Dark code theme" asChild>
	<div
		data-code-theme="github-dark"
		class="w-[52rem] max-w-[94vw] overflow-hidden rounded-xl border border-surface-300-700"
	>
		<CodeBlock {lines} annotations={[]} {fileKey} annotatable={false} />
	</div>
</Story>

<Story name="Read-only annotation" asChild>
	<div class="w-[52rem] max-w-[94vw] overflow-hidden rounded-xl border border-surface-300-700">
		<CodeBlock {lines} {annotations} {fileKey} annotatable={false} />
	</div>
</Story>

<Story name="External comment rail" asChild>
	<div class="w-[52rem] max-w-[94vw] overflow-hidden rounded-xl border border-surface-300-700">
		<CodeBlock
			{lines}
			{annotations}
			{fileKey}
			externalAnnotationIds={new Set(annotations.map((annotation) => annotationId(annotation)))}
			highlightedAnnotationId="complexity-note"
			onAnnotationActivate={() => undefined}
		/>
	</div>
</Story>
