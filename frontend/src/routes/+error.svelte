<script lang="ts">
	import { page } from '$app/state';
	import { resolve } from '$app/paths';
	import AppErrorPage from '$lib/components/AppErrorPage.svelte';
	import { isPublicPath } from '$lib/auth/public-paths';
	import { m } from '$lib/paraglide/messages';

	const status = $derived(page.status);
	// The course role gate throws from a layout, and SvelteKit resolves a layout error against the
	// boundary above it, so this root page is where a 403 actually lands.
	const forbidden = $derived(status === 403);
	const heading = $derived(
		forbidden
			? m.error_forbidden_title()
			: status === 404
				? m.error_not_found_title()
				: m.error_generic_title()
	);
	const title = $derived(`${status} · Hanami`);
	const fallbackMessage = $derived(
		forbidden
			? m.error_forbidden_body()
			: status === 404
				? m.error_not_found_body()
				: m.error_generic_body()
	);
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

<AppErrorPage
	{status}
	{heading}
	message={forbidden ? undefined : page.error?.message}
	{fallbackMessage}
	backHref={resolve('/')}
	backLabel={m.error_back_home()}
	requestId={page.error?.requestId}
	element={isPublicPath(page.url.pathname) ? 'main' : 'div'}
/>
