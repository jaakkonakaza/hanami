<script lang="ts">
	import { page } from '$app/state';
	import { resolve } from '$app/paths';
	import AppErrorPage from '$lib/components/AppErrorPage.svelte';
	import { m } from '$lib/paraglide/messages';
</script>

<svelte:head>
	<title>{m.error_course_title()} · Hanami</title>
</svelte:head>

<AppErrorPage
	status={page.status}
	heading={m.error_course_title()}
	message={page.error?.message}
	fallbackMessage={m.error_course_body()}
	backHref={resolve('/')}
	backLabel={m.error_course_back()}
	requestId={page.error?.requestId}
/>
