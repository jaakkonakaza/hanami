<script lang="ts">
	import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import RootLayout from './+layout.svelte';
	import type { LayoutData } from './$types';

	const data = {
		signin: false,
		me: null,
		isMac: false,
		docsUrl: 'https://docs.example',
		preferences: EMPTY_USER_PREFERENCES,
		viewport: 'wide',
		ltiError: null,
		ltiRequestId: undefined,
		aplusUrl: null
	} satisfies LayoutData;
</script>

<RootLayout {data}>
	<p>Standalone privacy content</p>
</RootLayout>
