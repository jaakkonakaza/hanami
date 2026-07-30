<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { newAnnotation } from '$lib/annotations/annotations';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { doc, helloBest, loadedFilesFor, utilBest, week } from '$lib/review/test-fixtures';
	import MobileBar from './MobileBar.svelte';
	import OrphanedComments from './OrphanedComments.svelte';
	import VersionSwitch from './VersionSwitch.svelte';

	let { surface }: { surface: 'orphaned' | 'version' | 'mobile' } = $props();
	const selectedSurface = untrack(() => surface);
	const helloAnnotation = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 8 },
		{ id: 'HelloOrphan1', contentHtml: '<p>Preserve this comment when changing versions.</p>' }
	);
	const utilAnnotation = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 6 },
		{ id: 'UtilOrphan01', contentHtml: '<p>Restore this helper to the document.</p>' }
	);
	const blocks =
		selectedSurface === 'orphaned'
			? []
			: [
					{ type: 'file' as const, id: 'hello-block', ref: parseFileKey(helloBest) },
					{ type: 'comment' as const, id: 'summary', content: '<p>Overall summary</p>' }
				];
	const review = new ReviewState({
		courseId: 7,
		studentId: '123',
		lang: 'en',
		documentId: 'review-1',
		openSource: 'blocks',
		document: doc({
			blocks,
			fileAnnotations: {
				[helloBest]: [helloAnnotation],
				...(selectedSurface === 'orphaned' ? { [utilBest]: [utilAnnotation] } : {})
			}
		}),
		initialFiles: loadedFilesFor({
			courseId: 7,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		}),
		loadFiles: async (input) => loadedFilesFor(input),
		saveDocument: async () => ({ success: true, documentId: 'review-1' })
	});
	review.setTree([week()], true);
	onDestroy(() => review.dispose());
</script>

{#if surface === 'orphaned'}
	<div class="flex min-h-96 w-[32rem] max-w-[94vw] items-start justify-end bg-surface-100-900 p-5">
		<OrphanedComments {review} open />
	</div>
{:else if surface === 'version' && review.fileBlockViews[0]}
	<div class="flex min-h-96 w-[32rem] max-w-[94vw] items-start justify-end bg-surface-100-900 p-5">
		<VersionSwitch
			{review}
			view={review.fileBlockViews[0]}
			open
			onSwitch={() => undefined}
			onAddAsBlock={() => undefined}
		/>
	</div>
{:else}
	<div class="relative h-40 w-[28rem] max-w-[94vw] overflow-hidden rounded-xl bg-surface-100-900">
		<MobileBar
			{review}
			hidden={false}
			onFiles={() => undefined}
			onAddComment={() => undefined}
			onEmail={() => undefined}
			onUndo={() => undefined}
			onRedo={() => undefined}
		/>
	</div>
{/if}
