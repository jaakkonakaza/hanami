<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import PaneSectionLabel from './PaneSectionLabel.svelte';

	const { Story } = defineMeta({
		title: 'Components/Pane section label',
		component: PaneSectionLabel,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="In pane" asChild>
	<aside class="w-64 rounded-xl border border-surface-300-700 bg-surface-50-950 p-4">
		<PaneSectionLabel>Submission files</PaneSectionLabel>
		<ul class="mt-3 space-y-2 text-sm">
			<li>src/main.py</li>
			<li>src/parser.py</li>
			<li>tests/test_parser.py</li>
		</ul>
	</aside>
</Story>
