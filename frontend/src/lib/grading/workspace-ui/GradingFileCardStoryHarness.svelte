<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { newAnnotation } from '$lib/annotations/annotations';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import type { LoadedFile } from '$lib/review/review-files';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { doc, helloBest, loadedFilesFor, week } from '$lib/review/test-fixtures';
	import type { Rubric } from '$lib/grading/rubric-model';
	import GradingFileCard from './GradingFileCard.svelte';

	const categoryId = 'Category0001';
	const phraseId = 'Phrase000001';
	let { variant = 'code' }: { variant?: 'code' | 'image' | 'download' | 'error' | 'readonly' } =
		$props();
	const selectedVariant = untrack(() => variant);
	const ref = parseFileKey(helloBest);
	const baseFile = loadedFilesFor({
		courseId: 7,
		weekId: ref.weekId,
		module: ref.module,
		exerciseId: ref.exerciseId,
		submissionId: ref.submissionId
	})[0] as Extract<LoadedFile, { kind: 'code' }>;
	const previewImage = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(`
		<svg xmlns="http://www.w3.org/2000/svg" width="640" height="260" viewBox="0 0 640 260">
			<rect width="640" height="260" rx="24" fill="#fadae8"/>
			<circle cx="200" cy="130" r="70" fill="#a8557f"/>
			<circle cx="440" cy="130" r="70" fill="#315c8c"/>
		</svg>
	`)}`;
	const loadedFile: LoadedFile =
		selectedVariant === 'image'
			? {
					...baseFile,
					kind: 'image',
					image: {
						dataUrl: previewImage,
						aplusUrl: 'https://plus.cs.aalto.fi/submissions/5002/files/diagram.svg'
					}
				}
			: selectedVariant === 'download'
				? {
						...baseFile,
						kind: 'download',
						download: {
							aplusUrl: 'https://plus.cs.aalto.fi/submissions/5002/files/results.csv',
							source: 'file'
						}
					}
				: baseFile;
	const annotation = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 8 },
		{
			id: 'GradingNote1',
			contentHtml: '<p>Explain this invariant before returning.</p>',
			categoryId,
			phraseId,
			tone: 'improve'
		}
	);
	const review = new ReviewState({
		courseId: 7,
		studentId: '42',
		lang: 'en',
		documentId: null,
		document: doc({ fileAnnotations: { [helloBest]: [annotation] } }),
		initialFiles: [loadedFile],
		loadFiles: async () => [loadedFile],
		saveDocument: async () => ({ success: true, documentId: 'review-1' })
	});
	review.setTree([week()], true);
	review.openKeys.add(helloBest);
	if (selectedVariant === 'error') review.cache.set(helloBest, 'error');
	const rubric: Rubric = {
		title: 'Graph algorithms',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: categoryId,
				title: { en: 'Correctness' },
				maxPoints: 6,
				phrases: [
					{
						id: phraseId,
						points: 2,
						tone: 'improve',
						text: { en: 'Explain the invariant.' }
					}
				]
			}
		]
	};
	onDestroy(() => review.dispose());
</script>

{#if review.openFileViews[0]}
	<div class="w-[56rem] max-w-[96vw]">
		<GradingFileCard
			{review}
			view={review.openFileViews[0]}
			{rubric}
			lang="en"
			readonly={selectedVariant === 'readonly'}
			activeCategoryId={categoryId}
			onSelectionChange={() => undefined}
			onSelectPhrase={() => undefined}
		/>
	</div>
{/if}
