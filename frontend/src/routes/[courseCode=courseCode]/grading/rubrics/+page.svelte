<script lang="ts">
	import RubricListPage from '$lib/grading/rubric-editor/RubricListPage.svelte';

	let { data } = $props();
</script>

<RubricListPage {data} />
