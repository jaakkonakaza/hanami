<script lang="ts">
	import AnnotationRail from '$lib/annotations/AnnotationRail.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from '$lib/annotations/annotation-navigation.svelte';
	import { annotationToneColors } from '$lib/annotations/tone-colors';
	import type {
		AssessmentFeedbackGroup,
		AssessmentFeedbackItem,
		AssessmentFeedbackView
	} from '$lib/grading/assessment-feedback';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import StaticCode from '$lib/static-code/StaticCode.svelte';
	import { commentPlacement, EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { formatNumber } from '$lib/utils/number';
	import { m } from '$lib/paraglide/messages';
	import { anchorElementId } from '$lib/review/deep-link';

	let { view }: { view: AssessmentFeedbackView } = $props();

	const navigation = provideAnnotationNavigation(new AnnotationNavigationController());
	const userPreferences = getUserPreferencesState();
	const viewport = getViewport();
	const commentsInRail = $derived(
		commentPlacement(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES, viewport.wide) ===
			'rail'
	);
	const codeItems = $derived(
		[
			...view.categories.flatMap((category) =>
				category.groups.flatMap((group) =>
					group.items
						.filter((item) => item.code)
						.map((item) => ({ item, context: `${category.title} · ${item.code!.filename}` }))
				)
			),
			...view.uncategorized.flatMap((group) =>
				group.items
					.filter((item) => item.code)
					.map((item) => ({ item, context: item.code!.filename }))
			)
		].map(({ item, context }) => ({ id: item.id, sourceContext: context, item }))
	);
	const showRail = $derived(commentsInRail && codeItems.length > 0);

	function sourceAttachment(node: HTMLElement, id: string) {
		return navigation.registerSource(id, {
			reveal: () => node.scrollIntoView({ block: 'center' }),
			focus: () => node.focus({ preventScroll: true })
		});
	}

	function categoryPoints(category: AssessmentFeedbackView['categories'][number]): string {
		if (category.points === null) return view.unratedLabel;
		return `${formatNumber(category.points, view.numberLocale)}/${formatNumber(
			category.maxPoints,
			view.numberLocale
		)}`;
	}
</script>

{#snippet itemContent(item: AssessmentFeedbackItem, rail: boolean)}
	<div
		class={[
			'rounded-lg border border-surface-300-700 bg-surface-100-900 p-3 text-surface-900-100',
			rail ? 'shadow-sm' : 'space-y-2'
		]}
	>
		{#if item.code}
			{@render codeExcerpt(item)}
		{/if}
		<div class={item.code ? 'mt-3' : undefined}>
			<SanitizedHtml html={item.contentHtml} />
		</div>
	</div>
{/snippet}

{#snippet feedbackGroups(groups: AssessmentFeedbackGroup[])}
	{#each groups as group (group.tone)}
		{@const colors = annotationToneColors[group.tone]}
		<div class="space-y-3">
			{#if group.heading}
				<h4
					class="font-display text-base font-semibold"
					style={`color: light-dark(${colors.heading}, ${colors.headingDark})`}
				>
					{group.heading}
				</h4>
			{/if}
			{#each group.items as item (item.id)}
				{#if item.code}
					{#if showRail}
						<div
							id={anchorElementId({ kind: 'annotation', id: item.id })}
							class="relative scroll-m-24 rounded-lg"
						>
							<button
								type="button"
								aria-label={`${m.code_open_annotation()}: ${item.code.filename}:${item.code.line}`}
								class="absolute inset-0 z-10 rounded-lg focus:outline-none focus-visible:ring-2 focus-visible:ring-focus-ring"
								{@attach (node) => sourceAttachment(node, item.id)}
								onclick={() => void navigation.revealRailEntry(item.id)}
							></button>
							<div class="pointer-events-none">
								{@render codeExcerpt(item)}
							</div>
						</div>
					{:else}
						<div
							id={anchorElementId({ kind: 'annotation', id: item.id })}
							class="scroll-m-6 space-y-2"
						>
							{@render codeExcerpt(item)}
							<div
								class="rounded-lg border border-surface-300-700 bg-surface-100-900 p-3 text-surface-900-100"
							>
								<SanitizedHtml html={item.contentHtml} />
							</div>
						</div>
					{/if}
				{:else}
					<div id={anchorElementId({ kind: 'annotation', id: item.id })} class="scroll-m-6">
						{@render itemContent(item, false)}
					</div>
				{/if}
			{/each}
		</div>
	{/each}
{/snippet}

{#snippet codeExcerpt(item: AssessmentFeedbackItem)}
	{@const colors = annotationToneColors[item.tone]}
	{#if item.code}
		<p class="mb-1 font-mono text-xs text-surface-600-400">
			{item.code.filename}:{item.code.line}
		</p>
		{#if item.code.block.lines.length > 0}
			<StaticCode
				code={item.code.block}
				colorScheme="light-dark"
				themeAware
				overflow="wrap"
				highlight={{ light: colors.highlight, dark: colors.highlightDark }}
			/>
		{/if}
	{/if}
{/snippet}

{#snippet railContent(entry: (typeof codeItems)[number])}
	{@render itemContent(entry.item, true)}
{/snippet}

<div
	data-assessment-feedback
	class={showRail ? 'grid min-w-0 gap-6 lg:grid-cols-[minmax(0,1fr)_25rem]' : 'min-w-0'}
>
	<div class="min-w-0 space-y-6">
		{#if view.generalFeedbackHtml}
			<div class="rounded-lg bg-surface-100-900 p-4 text-center">
				<SanitizedHtml html={view.generalFeedbackHtml} />
			</div>
		{/if}

		{#each view.categories as category, categoryIndex (categoryIndex)}
			<section class="space-y-4">
				<h3 class="text-lg font-semibold text-surface-950-50">
					{category.title}: {categoryPoints(category)}
				</h3>
				{#if category.ratingTitle}
					<p class="-mt-2 text-sm text-surface-600-400">
						<strong>{category.ratingTitle}</strong>
						{#if category.ratingDescriptor}: {category.ratingDescriptor}{/if}
					</p>
				{/if}
				{@render feedbackGroups(category.groups)}
				{#if category.commentHtml}
					<div class="text-surface-800-200">
						<SanitizedHtml html={category.commentHtml} />
					</div>
				{/if}
			</section>
		{/each}

		{@render feedbackGroups(view.uncategorized)}

		{#if view.total}
			<p class="font-display font-semibold text-surface-950-50">
				{view.total.heading}: {formatNumber(view.total.points, view.numberLocale)}/{formatNumber(
					view.total.maxPoints,
					view.numberLocale
				)}
			</p>
		{/if}
	</div>

	{#if showRail}
		<div class="min-w-0 border-l border-surface-200-800">
			<AnnotationRail
				label={m.students_table_comments()}
				entries={codeItems}
				content={railContent}
				class="sticky top-0 max-h-full"
			/>
		</div>
	{/if}
</div>
