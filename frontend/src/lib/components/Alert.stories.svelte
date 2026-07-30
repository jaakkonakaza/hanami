<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import Alert from './Alert.svelte';

	const { Story } = defineMeta({
		title: 'Components/Alert',
		component: Alert,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Tones" asChild>
	<div class="grid w-[32rem] max-w-[90vw] gap-3">
		<Alert tone="info">Information that gives additional context.</Alert>
		<Alert tone="success">The operation completed successfully.</Alert>
		<Alert tone="warning">Review this value before continuing.</Alert>
		<Alert tone="error">The operation could not be completed.</Alert>
	</div>
</Story>
