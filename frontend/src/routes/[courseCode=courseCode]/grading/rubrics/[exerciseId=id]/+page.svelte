<script lang="ts">
	import RubricEditorPage from '$lib/grading/rubric-editor/RubricEditorPage.svelte';

	let { data } = $props();
</script>

{#key data.exerciseId}
	<RubricEditorPage {data} />
{/key}
