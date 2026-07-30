<script lang="ts">
	import { annotationToneColors } from '$lib/annotations/tone-colors';
	import type { AssessmentFeedbackView } from '$lib/grading/assessment-feedback';
	import StaticCode from '$lib/static-code/StaticCode.svelte';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { formatNumber } from '$lib/utils/number';

	let { view }: { view: AssessmentFeedbackView } = $props();

	const TEXT = 'light-dark(#3f3f46,#e4e4e7)';
	const MUTED = 'light-dark(#52525b,#a1a1aa)';
	const SYSTEM_SANS = 'ui-sans-serif,system-ui,sans-serif';
	const SYSTEM_MONO = 'ui-monospace,SFMono-Regular,Menlo,Consolas,monospace';

	function categoryPoints(category: AssessmentFeedbackView['categories'][number]): string {
		if (category.points === null) return view.unratedLabel;
		return `${formatNumber(category.points, view.numberLocale)}/${formatNumber(
			category.maxPoints,
			view.numberLocale
		)}`;
	}
</script>

<div
	data-assessment-feedback
	style="color-scheme: light dark; color: {TEXT}; font: 14px/1.5 {SYSTEM_SANS};"
>
	{#if view.generalFeedbackHtml}
		<div style="margin: 0 0 20px;">
			<SanitizedHtml html={view.generalFeedbackHtml} />
		</div>
	{/if}

	{#each view.categories as category, categoryIndex (categoryIndex)}
		<section style="margin: 24px 0;">
			<h3
				style="margin: 0 0 12px; color: light-dark(#18181b, #f4f4f5); font: 600 18px {SYSTEM_SANS};"
			>
				{category.title}: {categoryPoints(category)}
			</h3>
			{#if category.ratingTitle}
				<p style="margin: -6px 0 8px; color: {MUTED};">
					<strong>{category.ratingTitle}</strong>
					{#if category.ratingDescriptor}: {category.ratingDescriptor}{/if}
				</p>
			{/if}
			{@render feedbackGroups(category.groups)}
			{#if category.commentHtml}
				<div style="margin-top: 12px;">
					<SanitizedHtml html={category.commentHtml} />
				</div>
			{/if}
		</section>
	{/each}

	{@render feedbackGroups(view.uncategorized)}

	{#if view.total}
		<p style="margin-bottom: 4px;">
			<strong
				>{view.total.heading}: {formatNumber(view.total.points, view.numberLocale)}/{formatNumber(
					view.total.maxPoints,
					view.numberLocale
				)}</strong
			>
		</p>
	{/if}
</div>

{#snippet feedbackGroups(groups: AssessmentFeedbackView['uncategorized'])}
	{#each groups as group (group.tone)}
		{@const colors = annotationToneColors[group.tone]}
		{#if group.heading}
			<h4 style="color: light-dark({colors.heading}, {colors.headingDark}); margin: 16px 0 8px;">
				{group.heading}
			</h4>
		{/if}
		<ul style="margin: 0; padding: 0;">
			{#each group.items as item, index (`${group.tone}-${index}`)}
				<li style="list-style: none; margin: 12px 0;">
					{#if item.code}
						<div style="margin: 0 0 8px; color: {MUTED}; font: 12px {SYSTEM_MONO};">
							{item.code.filename}:{item.code.line}
						</div>
						{#if item.code.block.lines.length > 0}
							<StaticCode
								code={item.code.block}
								colorScheme="light-dark"
								overflow="wrap"
								highlight={{ light: colors.highlight, dark: colors.highlightDark }}
							/>
						{/if}
					{/if}
					<div style="margin-top: 8px; color: light-dark(#18181b, #fafafa);">
						<SanitizedHtml html={item.contentHtml} />
					</div>
				</li>
			{/each}
		</ul>
	{/each}
{/snippet}
