<script lang="ts">
	import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import RootLayout from './+layout.svelte';
	import RootNavbarControllerProbe from './RootNavbarControllerProbe.svelte';
	import type { LayoutData } from './$types';

	let {
		kind
	}: {
		kind: 'grading-submissions' | 'staff-feedback' | 'review';
	} = $props();

	const data = {
		signin: false,
		me: { userId: 1, username: 'teacher', fullName: 'Test Teacher', email: null },
		isMac: false,
		docsUrl: 'https://docs.example',
		preferences: EMPTY_USER_PREFERENCES,
		viewport: 'narrow',
		ltiError: null,
		ltiRequestId: undefined,
		aplusUrl: null
	} satisfies LayoutData;
</script>

<RootLayout {data}>
	<RootNavbarControllerProbe {kind} />
</RootLayout>
