<script lang="ts">
	import { setContext } from 'svelte';
	import { beforeNavigate, goto } from '$app/navigation';
	import { page } from '$app/state';
	import ClipboardCheckIcon from '@lucide/svelte/icons/clipboard-check';
	import MessageSquareTextIcon from '@lucide/svelte/icons/message-square-text';
	import CircleHelpIcon from '@lucide/svelte/icons/circle-help';
	import SettingsIcon from '@lucide/svelte/icons/settings';
	import {
		COURSE_HIGHLIGHT_LANGUAGES_CONTEXT,
		type CourseHighlightLanguages
	} from '$lib/course/highlight-languages-context';
	import { m } from '$lib/paraglide/messages';
	import RouteTabs, { type RouteTab } from '$lib/navigation/RouteTabs.svelte';
	import { canOpenRoute } from '$lib/auth/course-role';
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';

	let { data, children } = $props();
	setContext<CourseHighlightLanguages>(
		COURSE_HIGHLIGHT_LANGUAGES_CONTEXT,
		() => data.course?.highlightLanguages ?? []
	);

	let storedGradingHref = $state<string | null>(null);
	const activeSegment = $derived(page.url.pathname.split('/')[2] ?? 'feedbacks');

	beforeNavigate(() => {
		if (activeSegment === 'grading') {
			storedGradingHref = `${page.url.pathname}${page.url.search}`;
		}
	});

	const tabs: RouteTab[] = $derived.by(() => {
		const course = data.course;
		if (!course) return [];
		const base = `/${course.slug}`;
		const items: RouteTab[] = [
			{
				href: `${base}/feedbacks`,
				label: m.course_tab_feedbacks(),
				value: 'feedbacks',
				icon: MessageSquareTextIcon
			},
			{
				href: `${base}/code-questions`,
				label: m.course_tab_code_questions(),
				value: 'code-questions',
				icon: CircleHelpIcon
			}
		];
		if (canOpenRoute(course, '/[courseCode=courseCode]/grading')) {
			items.push({
				href: storedGradingHref?.startsWith(`${base}/grading`)
					? storedGradingHref
					: `${base}/grading`,
				label: m.course_tab_grading(),
				value: 'grading',
				icon: ClipboardCheckIcon
			});
		}
		if (canOpenRoute(course, '/[courseCode=courseCode]/settings')) {
			items.push({
				href: `${base}/settings`,
				label: m.course_tab_settings(),
				value: 'settings',
				icon: SettingsIcon
			});
		}
		return items;
	});

	const courseViewKey = $derived(
		[
			data.course?.id ?? 'none',
			activeSegment,
			...Object.entries(page.params)
				.sort(([left], [right]) => left.localeCompare(right))
				.flat()
		].join(':')
	);
	const navigationHidden = $derived(Boolean(page.data.hideCourseTabs));
</script>

{#snippet courseTabs()}
	{#if tabs.length > 0 && !navigationHidden}
		<div class="contents">
			<RouteTabs
				label={data.course?.name}
				items={tabs}
				active={activeSegment}
				onnavigate={(href) => void goto(href)}
				class="z-30 shrink-0 overflow-x-auto overflow-y-hidden border-b border-surface-300-700 bg-surface-50-950 px-3"
			/>
		</div>
	{/if}
{/snippet}

<div class="flex min-h-0 flex-1 flex-col">
	{#if activeSegment !== 'grading'}
		{@render courseTabs()}
	{/if}

	<ScrollRegion class="flex flex-col">
		{#if activeSegment === 'grading'}
			{@render courseTabs()}
		{/if}
		{#key courseViewKey}
			{@render children?.()}
		{/key}
	</ScrollRegion>
</div>
