<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import PublicationDialog from './PublicationDialog.svelte';

	let {
		published = false,
		targetPublished = true,
		saveFails = false
	}: {
		published?: boolean;
		targetPublished?: boolean;
		saveFails?: boolean;
	} = $props();

	const initialPublished = untrack(() => published);
	const shouldFail = untrack(() => saveFails);
	const review = new ReviewState({
		courseId: 7,
		studentId: '42',
		lang: 'en',
		documentId: 'review-1',
		openSource: 'blocks',
		document: {
			studentId: '42',
			title: 'Week 1 feedback',
			sharedWithStudent: initialPublished,
			blocks: [],
			fileAnnotations: {}
		},
		loadFiles: async () => [],
		saveDocument: async () => {
			if (shouldFail) throw new Error('offline');
			return { success: true, documentId: 'review-1' };
		}
	});

	onDestroy(() => review.dispose());
</script>

<PublicationDialog {review} published={targetPublished} onclose={() => undefined} />
