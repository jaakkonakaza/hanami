<script lang="ts">
	import { page } from '$app/state';
	import MailIcon from '@lucide/svelte/icons/mail';
	import ClipboardListIcon from '@lucide/svelte/icons/clipboard-list';
	import ArrowRightIcon from '@lucide/svelte/icons/arrow-right';
	import { m } from '$lib/paraglide/messages';
	import StaffFeedbackPage from '$lib/feedback/ui/StaffFeedbackPage.svelte';
	import StudentFeedbackSkeleton from '$lib/feedback/ui/StudentFeedbackSkeleton.svelte';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import ListLinkCard from '$lib/components/ListLinkCard.svelte';
	import { pageTitle } from '$lib/utils/page-title';
	import { APP_TIME_ZONE, formatDay } from '$lib/utils/date';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { feedbackListLoadKey } from '$lib/navigation/load-keys';
	import StreamedRegionView from '$lib/navigation/StreamedRegionView.svelte';

	let { data } = $props();

	const title = $derived(pageTitle(m.feedback_title(), data.course?.name));

	function nextFeedbackHref(cursor: {
		document: string | null;
		assessment: string | null;
	}): string {
		const url = new URL(page.url);
		if (cursor.assessment) url.searchParams.set('assessmentCursor', cursor.assessment);
		else url.searchParams.delete('assessmentCursor');
		if (cursor.document) url.searchParams.set('documentCursor', cursor.document);
		else url.searchParams.delete('documentCursor');
		return `${url.pathname}${url.search}`;
	}
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

{#if data.course && data.course.role !== 'STUDENT' && data.staffRegion}
	{@const course = data.course}
	<StreamedRegionView source={data.staffRegion}>
		{#snippet pending()}<StaffFeedbackPage
				{course}
				staff={data.staffInitial}
				rosterPending
			/>{/snippet}
		{#snippet children(staff)}<StaffFeedbackPage {course} {staff} />{/snippet}
		{#snippet error(requestId)}<StaffFeedbackPage {course} staff={data.staffInitial} />
			<RegionLoadError dependency={feedbackListLoadKey(course.id)} {requestId} />{/snippet}
	</StreamedRegionView>
{:else if data.course?.role === 'STUDENT' && data.studentRegion}
	{@const course = data.course}
	<StreamedRegionView source={data.studentRegion}>
		{#snippet pending()}<StudentFeedbackSkeleton />{/snippet}
		{#snippet children(student)}
			<div class="mx-auto w-full max-w-4xl space-y-10 p-6 md:p-10">
				<h2 class="sr-only">{m.feedback_title()}</h2>

				{#if student.items.length === 0}
					<EmptyState title={m.feedback_empty_title()} body={m.feedback_empty_body()} />
				{/if}

				{#if student.items.length > 0}
					<ul class="space-y-3">
						{#each student.items as item (item.kind === 'document' ? item.id : item.assessmentRef)}
							<li>
								{#if item.kind === 'document'}
									<ListLinkCard
										href={`/${course.slug}/feedbacks/${item.id}`}
										icon={MailIcon}
										title={item.title || m.feedback_review_heading()}
										subtitle={`${formatDay(item.updatedAtMillis)} · ${m.code_tree_comment_count({ count: item.commentCount })}`}
									/>
								{:else}
									<ListLinkCard
										href={`/${course.slug}/feedbacks/assessments/${item.assessmentRef}`}
										icon={ClipboardListIcon}
										title={item.rubricTitle}
										subtitle={`${m.feedback_graded_on({
											date: item.sentAtMillis,
											timeZone: APP_TIME_ZONE
										})} · ${m.feedback_grade_points({
											points: item.totalPoints,
											max: item.maxPoints
										})}`}
									/>
								{/if}
							</li>
						{/each}
					</ul>
				{/if}

				{#if student.nextCursor}
					<div class="flex justify-end">
						<a
							href={nextFeedbackHref(student.nextCursor)}
							class="btn inline-flex items-center gap-2 preset-tonal"
						>
							{m.feedback_next_items()}
							<ArrowRightIcon class="size-4" aria-hidden="true" />
						</a>
					</div>
				{/if}
			</div>
		{/snippet}
		{#snippet error(requestId)}
			<RegionLoadError dependency={feedbackListLoadKey(course.id)} {requestId} />
		{/snippet}
	</StreamedRegionView>
{/if}
