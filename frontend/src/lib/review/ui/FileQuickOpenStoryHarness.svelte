<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import { ann, doc, helloBest, loadedFilesFor, week } from '$lib/review/test-fixtures';
	import FileQuickOpen from './FileQuickOpen.svelte';

	let { query = '' }: { query?: string } = $props();
	const initialQuery = untrack(() => query);
	const review = new ReviewState({
		courseId: 7,
		studentId: '123',
		lang: 'en',
		documentId: 'review-1',
		openSource: 'blocks',
		document: doc({
			blocks: [{ type: 'file', id: 'hello-block', ref: parseFileKey(helloBest) }],
			fileAnnotations: { [helloBest]: [ann('<p>Explain this branch.</p>')] }
		}),
		loadFiles: async (input) => loadedFilesFor(input),
		saveDocument: async () => ({ success: true, documentId: 'review-1' })
	});

	review.setTree([week()], true);
	onDestroy(() => review.dispose());
</script>

<FileQuickOpen
	{review}
	query={initialQuery}
	onActivate={() => undefined}
	onclose={() => undefined}
/>
