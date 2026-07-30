<script lang="ts">
	import SaveToolbar from './SaveToolbar.svelte';
	import { createManualSave } from '$lib/utils/manual-save.svelte';

	let value = $state('initial');
	let saved = $state('initial');
	const controller = createManualSave({
		isDirty: () => value !== saved,
		changeKey: () => value,
		save: async () => {
			saved = value;
			return true;
		},
		discard: () => (value = saved),
		unsavedMessage: () => 'Unsaved changes'
	});
</script>

<button type="button" onclick={() => (value = 'edited')}>Edit value</button>
<SaveToolbar state={controller} />
