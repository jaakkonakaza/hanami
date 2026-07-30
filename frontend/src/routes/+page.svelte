<script lang="ts">
	import CourseCatalogPage from '$lib/course/ui/CourseCatalogPage.svelte';
	import type { PageData } from './$types';

	let { data }: { data: PageData } = $props();
</script>

<CourseCatalogPage {data} />
