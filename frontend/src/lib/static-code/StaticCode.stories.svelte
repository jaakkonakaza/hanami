<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { StaticCodeBlock } from './model';
	import StaticCode from './StaticCode.svelte';

	const code: StaticCodeBlock = {
		lines: [
			{
				line: 18,
				tokens: [
					{ text: 'fun ', color: '#8959a8', colorDark: '#c397d8', highlighted: false },
					{ text: 'shortestPath', color: '#4271ae', colorDark: '#7aa6da', highlighted: false },
					{ text: '(graph: Graph) {', color: null, colorDark: null, highlighted: false }
				]
			},
			{
				line: 19,
				tokens: [
					{ text: '  require', color: '#4271ae', colorDark: '#7aa6da', highlighted: true },
					{ text: '(graph.isNotEmpty())', color: null, colorDark: null, highlighted: true }
				]
			},
			{
				line: 20,
				tokens: [
					{ text: '  return ', color: '#8959a8', colorDark: '#c397d8', highlighted: false },
					{ text: 'dijkstra(graph)', color: null, colorDark: null, highlighted: false }
				]
			},
			{
				line: 21,
				tokens: [{ text: '}', color: null, colorDark: null, highlighted: false }]
			}
		]
	};

	const longCode: StaticCodeBlock = {
		lines: [
			{
				line: 1,
				tokens: [
					{
						text: 'const submitterNames = submission.members.map((member) => member.fullName ?? String(member.id)).join(" · ");',
						color: null,
						colorDark: null,
						highlighted: false
					}
				]
			}
		]
	};

	const { Story } = defineMeta({
		title: 'Static code/Renderer',
		component: StaticCode,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Deterministic read-only code renderer for feedback previews and email-safe output. Use the interactive CodeBlock or CodeEditor components when selection or editing is required.'
				}
			}
		}
	});
</script>

<Story name="Highlighted excerpt" asChild>
	<div class="w-[42rem] max-w-[92vw]">
		<StaticCode {code} />
	</div>
</Story>

<Story name="Wrapped without line numbers" asChild>
	<div class="w-80 max-w-[92vw]">
		<StaticCode code={longCode} overflow="wrap" showLineNumbers={false} />
	</div>
</Story>

<Story name="Email color scheme" asChild>
	<div class="w-[42rem] max-w-[92vw]">
		<StaticCode {code} colorScheme="email" />
	</div>
</Story>
