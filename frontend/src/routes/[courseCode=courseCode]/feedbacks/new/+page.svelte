<script lang="ts">
	import StudentReview from '$lib/review/ui/StudentReviewWorkspace.svelte';
	import { pageTitle } from '$lib/utils/page-title';
	import { untrack } from 'svelte';

	let { data } = $props();

	const courseName = $derived(data.course?.name);
	let studentName = $state<string | null>(
		untrack(() => (data.studentNameRegion.result?.ok ? data.studentNameRegion.result.value : null))
	);
	$effect(() => {
		let active = true;
		const region = data.studentNameRegion;
		studentName = region.result?.ok ? region.result.value : null;
		region.promise?.then(
			(value) => {
				if (active && value.ok) studentName = value.value;
			},
			() => undefined
		);
		return () => {
			active = false;
		};
	});
</script>

<svelte:head>
	<title>{pageTitle(studentName, courseName)}</title>
</svelte:head>

{#key `${data.studentId}:${data.documentData.documentId ?? 'new'}`}
	<StudentReview
		{data}
		document={data.documentData.document}
		documentId={data.documentData.documentId}
		updatedAtMillis={data.documentData.updatedAtMillis}
	/>
{/key}
