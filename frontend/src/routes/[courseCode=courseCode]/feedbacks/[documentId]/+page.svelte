<script lang="ts">
	import '$lib/files/codeblock-layout.css';
	import { loadMySubmissionFiles } from '$lib/feedback/feedback.remote';
	import { deserializeDocument } from '$lib/documents/schema';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';
	import { untrack } from 'svelte';

	let { data } = $props();

	const courseName = $derived(data.course?.name);

	const readOnlyReview = $derived(
		data.readOnly && data.sharedDocument
			? {
					id: data.sharedDocument.id,
					updatedAtMillis: data.sharedDocument.updatedAtMillis,
					doc: deserializeDocument(data.sharedDocument.document)
				}
			: null
	);
	const viewModule = $derived(
		readOnlyReview
			? await import('$lib/feedback/DocumentView.svelte')
			: await import('$lib/review/ui/StudentReviewWorkspace.svelte')
	);
	const DocumentView = $derived(
		viewModule.default as typeof import('$lib/feedback/DocumentView.svelte').default
	);
	const StudentReviewWorkspace = $derived(
		viewModule.default as typeof import('$lib/review/ui/StudentReviewWorkspace.svelte').default
	);

	let streamedStudentName = $state<string | null>(
		untrack(() => (data.studentNameRegion.result?.ok ? data.studentNameRegion.result.value : null))
	);
	$effect(() => {
		let cancelled = false;
		const region = data.studentNameRegion;
		streamedStudentName = region.result?.ok ? region.result.value : null;
		region.promise?.then(
			(name) => {
				if (!cancelled && name.ok) streamedStudentName = name.value;
			},
			() => {}
		);
		return () => {
			cancelled = true;
		};
	});
	const title = $derived(
		readOnlyReview
			? pageTitle(m.feedback_title(), courseName)
			: pageTitle(streamedStudentName, courseName)
	);
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

{#if readOnlyReview}
	<DocumentView
		courseId={data.course!.id}
		review={readOnlyReview}
		loadSubmissionFiles={(input) => loadMySubmissionFiles(input)}
	/>
{:else}
	{#key `${data.studentId}:${data.documentData.documentId ?? 'new'}`}
		<StudentReviewWorkspace
			{data}
			document={data.documentData.document}
			documentId={data.documentData.documentId}
			updatedAtMillis={data.documentData.updatedAtMillis}
			filesRegion={data.filesRegion}
		/>
	{/key}
{/if}
