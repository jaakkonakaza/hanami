<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { newAnnotation } from '$lib/annotations/annotations';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { doc, helloBest, loadedFilesFor, utilBest, week } from '$lib/review/test-fixtures';
	import DocumentOutline from './DocumentOutline.svelte';
	import FileBlockCard from './FileBlockCard.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';

	setToastState(new ToastState());

	let {
		surface,
		variant = 'default'
	}: {
		surface: 'file-card' | 'outline';
		variant?: 'default' | 'collapsed' | 'error' | 'external' | 'empty';
	} = $props();
	const selectedVariant = untrack(() => variant);

	const helloAnnotation = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 12 },
		{
			id: 'HelloNote001',
			contentHtml: '<p>Explain why this base case terminates the recursion.</p>',
			tone: 'improve'
		}
	);
	const utilAnnotation = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 8 },
		{
			id: 'UtilNote0001',
			contentHtml: '<p>This helper has a clear single responsibility.</p>',
			tone: 'good',
			staffOnly: true
		}
	);
	const blocks =
		selectedVariant === 'empty'
			? []
			: [
					{ type: 'comment' as const, id: 'intro', content: '<p>Overall feedback</p>' },
					{ type: 'file' as const, id: 'hello-block', ref: parseFileKey(helloBest) },
					{
						type: 'comment' as const,
						id: 'staff-note',
						content: '<p>Discuss the resubmission with the course staff.</p>',
						staffOnly: true
					},
					{ type: 'file' as const, id: 'util-block', ref: parseFileKey(utilBest) }
				];
	const initialFiles = [
		...loadedFilesFor({
			courseId: 7,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		}),
		...loadedFilesFor({
			courseId: 7,
			weekId: 1,
			module: 'exercise2',
			exerciseId: 102,
			submissionId: 6001
		})
	];
	const review = new ReviewState({
		courseId: 7,
		studentId: '123',
		lang: 'en',
		documentId: 'review-1',
		openSource: 'blocks',
		document: doc({
			blocks,
			fileAnnotations: { [helloBest]: [helloAnnotation], [utilBest]: [utilAnnotation] }
		}),
		initialFiles,
		loadFiles: async (input) => loadedFilesFor(input),
		saveDocument: async () => ({ success: true, documentId: 'review-1' })
	});
	review.setTree([week()], true);
	if (selectedVariant === 'error') review.cache.set(helloBest, 'error');

	onDestroy(() => review.dispose());
</script>

{#if surface === 'file-card' && review.fileBlockViews[0]}
	<div class="w-[56rem] max-w-[96vw]">
		<FileBlockCard
			{review}
			view={review.fileBlockViews[0]}
			collapsed={selectedVariant === 'collapsed'}
			highlight={selectedVariant === 'default'}
			canMoveUp
			canMoveDown
			onToggleCollapse={() => undefined}
			onMoveUp={() => undefined}
			onMoveDown={() => undefined}
			onRemove={() => undefined}
			onRevealInTree={() => undefined}
			onAddVersion={() => undefined}
			onNavigateUp={() => undefined}
			onNavigateDown={() => undefined}
			commentsExternal={selectedVariant === 'external'}
			highlightedAnnotationId={selectedVariant === 'external' ? 'hello-note' : null}
			onAnnotationActivate={() => undefined}
		/>
	</div>
{:else if surface === 'outline'}
	<div
		class="flex h-[34rem] w-96 max-w-[94vw] flex-col rounded-xl border border-surface-300-700 bg-surface-50-950"
	>
		<DocumentOutline
			{review}
			activeBlockId={selectedVariant === 'empty' ? null : 'hello-block'}
			onActivateTitle={() => undefined}
			onActivateBlock={() => undefined}
			onActivateAnnotation={() => undefined}
		/>
	</div>
{/if}
