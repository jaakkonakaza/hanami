<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { ANNOTATION_TONES } from './tone';
	import ToneDot from './ToneDot.svelte';

	const { Story } = defineMeta({
		title: 'Annotations/Tone dot',
		component: ToneDot,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Tones" asChild>
	<div class="flex items-center gap-5">
		{#each ANNOTATION_TONES as tone (tone)}
			<span class="flex items-center gap-2 text-sm"><ToneDot {tone} />{tone}</span>
		{/each}
	</div>
</Story>
