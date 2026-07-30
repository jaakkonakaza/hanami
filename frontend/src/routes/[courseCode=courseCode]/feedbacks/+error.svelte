<script lang="ts">
	import { resolve } from '$app/paths';
	import { page } from '$app/state';
	import AppErrorPage from '$lib/components/AppErrorPage.svelte';
	import { m } from '$lib/paraglide/messages';
</script>

<svelte:head>
	<title>{m.error_feedback_title()} · Hanami</title>
</svelte:head>

<AppErrorPage
	status={page.status}
	heading={m.error_feedback_title()}
	message={page.error?.message}
	fallbackMessage={m.error_feedback_body()}
	backHref={resolve(`/${page.params.courseCode}/feedbacks`)}
	backLabel={m.error_feedback_back()}
	requestId={page.error?.requestId}
/>
