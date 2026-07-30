<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import TokenGate from './TokenGate.svelte';

	const { Story } = defineMeta({
		title: 'Auth/Token gate',
		component: TokenGate,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Blocking" asChild>
	<TokenGate />
</Story>

<Story name="LTI fallback" asChild>
	<TokenGate ltiFailed aplusUrl="https://plus.cs.aalto.fi" onclose={() => undefined} />
</Story>

<Story name="Finnish API access token" globals={{ locale: 'fi' }} asChild>
	<TokenGate ltiFailed aplusUrl="https://plus.cs.aalto.fi" onclose={() => undefined} />
</Story>
