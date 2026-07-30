<script lang="ts">
	import ClipboardListIcon from '@lucide/svelte/icons/clipboard-list';
	import { tick, untrack } from 'svelte';
	import AssessmentFeedback from '$lib/grading/AssessmentFeedback.svelte';
	import StudentFeedbackInspector from '$lib/feedback/ui/StudentFeedbackInspector.svelte';
	import { anchorElementId, elementWhenReady } from '$lib/review/deep-link';
	import { scrollToElement } from '$lib/utils/scroll';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';
	import { APP_TIME_ZONE } from '$lib/utils/date';

	let { data } = $props();

	const title = $derived(pageTitle(data.assessment.rubricTitle, data.course.name));
	const files = $derived(
		data.assessment.files.map((file) => ({
			key: file.key,
			commentCount: file.annotationIds.length
		}))
	);
	let activeFileKey = $state(untrack(() => data.assessment.files[0]?.key));

	async function openFile(key: string) {
		const file = data.assessment.files.find((candidate) => candidate.key === key);
		const annotationId = file?.annotationIds[0];
		if (!annotationId) return;
		activeFileKey = key;
		await tick();
		const targetId = anchorElementId({ kind: 'annotation', id: annotationId });
		if ((await elementWhenReady(targetId)) === null) return;
		scrollToElement(targetId, { offset: 6 });
	}
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

{#snippet assessmentPane()}
	<div class="mx-auto w-full max-w-4xl space-y-6 p-6 md:p-10">
		<header class="space-y-1">
			<h2 class="flex items-center gap-2 text-lg font-semibold text-surface-950-50">
				<ClipboardListIcon class="size-5 text-primary-500" aria-hidden="true" />
				{data.assessment.rubricTitle}
			</h2>
			{#if data.assessment.sentAtMillis}
				<p class="font-display text-sm text-surface-600-400">
					{m.feedback_graded_on({
						date: data.assessment.sentAtMillis,
						timeZone: APP_TIME_ZONE
					})}
				</p>
			{/if}
		</header>
		<AssessmentFeedback view={data.assessment.feedback} />
	</div>
{/snippet}

<StudentFeedbackInspector
	{files}
	{activeFileKey}
	onFileActivate={(key) => void openFile(key)}
	document={assessmentPane}
	persistenceKey="student-assessment"
/>
