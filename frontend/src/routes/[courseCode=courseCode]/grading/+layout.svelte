<script lang="ts">
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import InboxIcon from '@lucide/svelte/icons/inbox';
	import LayoutDashboardIcon from '@lucide/svelte/icons/layout-dashboard';
	import ListChecksIcon from '@lucide/svelte/icons/list-checks';
	import { m } from '$lib/paraglide/messages';
	import RouteTabs from '$lib/navigation/RouteTabs.svelte';
	import { canOpenRoute } from '$lib/auth/course-role';

	let { data, children } = $props();

	const slug = $derived(data.course?.slug ?? '');
	const activeView = $derived(page.url.pathname.split('/')[3] || 'overview');
	const views = $derived(
		[
			{
				value: 'overview',
				href: `/${slug}/grading`,
				routeId: '/[courseCode=courseCode]/grading',
				label: m.grading_nav_overview(),
				icon: LayoutDashboardIcon
			},
			{
				value: 'rubrics',
				href: `/${slug}/grading/rubrics`,
				routeId: '/[courseCode=courseCode]/grading/rubrics',
				label: m.rubrics_title(),
				icon: ListChecksIcon
			},
			{
				value: 'submissions',
				href: `/${slug}/grading/submissions`,
				routeId: '/[courseCode=courseCode]/grading/submissions',
				label: m.submissions_title(),
				icon: InboxIcon
			}
		].filter((view) => canOpenRoute(data.course, view.routeId))
	);
	const navigationHidden = $derived(Boolean(page.data.hideCourseTabs));
</script>

<div
	class="contents"
	style:--grading-tabs-height={views.length > 1 && !navigationHidden
		? 'calc(var(--spacing) * 10 + 1px)'
		: '0px'}
>
	{#if views.length > 1 && !navigationHidden}
		<RouteTabs
			label={m.grading_index_title()}
			items={views}
			active={activeView}
			class="sticky top-0 z-20 shrink-0 overflow-x-auto overflow-y-hidden border-b border-surface-300-700 bg-surface-50-950 px-3"
			onnavigate={(href) => {
				const pathname = new URL(href, page.url).pathname;
				if (pathname !== page.url.pathname) void goto(pathname);
			}}
		/>
	{/if}

	{@render children?.()}
</div>
