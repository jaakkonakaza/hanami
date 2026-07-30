<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ActionHint from './ActionHint.svelte';

	const { Story } = defineMeta({
		title: 'Components/Action hint',
		component: ActionHint,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story
	name="Visible"
	args={{ id: 'unsaved-hint', message: 'Save before switching students.', visible: true }}
/>

<Story name="In context" asChild>
	<div class="grid w-80 max-w-[90vw] gap-2">
		<button type="button" class="btn preset-tonal" aria-describedby="reorder-hint">
			Move selection
		</button>
		<ActionHint id="reorder-hint" message="Finish editing the current comment first." visible />
	</div>
</Story>
