<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import NavigationProgress from './NavigationProgress.svelte';

	const { Story } = defineMeta({
		title: 'Components/Navigation progress',
		component: NavigationProgress,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Pending" args={{ active: true }} />
<Story name="Below navbar" args={{ active: true, belowNavbar: true }} />
<Story name="Long fallback delay" args={{ active: true, delay: 1500 }} />
