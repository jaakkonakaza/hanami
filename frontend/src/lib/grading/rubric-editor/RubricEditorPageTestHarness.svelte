<script lang="ts">
	import type { ComponentProps } from 'svelte';
	import { provideWorkspaceNavbarTarget } from '$lib/navbar/workspace-navbar-context.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import RubricEditorPage from './RubricEditorPage.svelte';

	let { data }: ComponentProps<typeof RubricEditorPage> = $props();
	setToastState(new ToastState());
	const navbar = provideWorkspaceNavbarTarget();
	const controller = $derived(navbar.controller);
	const rubricController = $derived(controller?.kind === 'rubric-editor' ? controller : null);
</script>

<RubricEditorPage {data} />

<button
	type="button"
	aria-label="Test save rubric"
	disabled={!rubricController?.save.dirty ||
		rubricController.save.saving ||
		!rubricController.save.formValid}
	onclick={() => void rubricController?.saveRubric()}
>
	Test save rubric
</button>
