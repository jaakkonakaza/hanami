<script lang="ts">
	import { Container, Section, Heading, Text, Button } from '@better-svelte-email/components';
	import { m } from '$lib/paraglide/messages';
	import hanamiHeader from '$lib/assets/hanami-header.svg?raw';
	import type { RenderedEmailItem } from './types';
	import { annotationToneColors } from '$lib/annotations/tone-colors';
	import StaticCode from '$lib/static-code/StaticCode.svelte';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { trustedStaticHtml } from '$lib/html/sanitized-html';

	let {
		title = 'Feedback',
		items = [] as RenderedEmailItem[],
		reviewUrl = '',
		graderName = '',
		replyToEmail = ''
	} = $props();

	const SYSTEM_SANS = 'ui-sans-serif, system-ui, sans-serif';
	const RICH_TEXT_CLASS = 'my-0 font-sans text-sm text-surface-900 dark:text-neutral-100';
</script>

<Container class="mx-auto max-w-lg px-4 py-8">
	<Section class="mb-6 rounded-xl bg-primary-200 px-4 py-3">
		<div style="width: 104px; height: 28px; line-height: 0;">
			<SanitizedHtml html={trustedStaticHtml(hanamiHeader)} />
		</div>
	</Section>
	<Heading
		as="h1"
		class="mt-0 mb-2 text-2xl font-semibold text-surface-950 dark:text-neutral-100"
		style={`font-family: ${SYSTEM_SANS};`}
	>
		{title}
	</Heading>
	{#if graderName}
		<Text class="mt-0 mb-6 font-sans text-sm text-surface-600 dark:text-neutral-400">
			{m.email_from_grader({ name: graderName })}
		</Text>
	{/if}

	{#each items as item, i (i)}
		{#if item.type === 'comment'}
			<Text as="div" class={RICH_TEXT_CLASS}>
				<SanitizedHtml html={item.contentHtml} />
			</Text>
		{:else}
			<Heading
				as="h2"
				class="mt-8 mb-1 text-sm font-medium text-surface-900 dark:text-neutral-100"
				style={`font-family: ${SYSTEM_SANS};`}
			>
				{item.filename}
			</Heading>
			{#if item.assignmentName}
				<Text class="mt-0 mb-1 font-sans text-xs text-surface-600 dark:text-neutral-400">
					{m.email_assignment_label({ assignment: item.assignmentName })}
				</Text>
			{/if}
			{#each item.annotations as annotation, j (j)}
				{@const tone = annotationToneColors[annotation.tone]}
				<Text class="mt-4 mb-1 font-mono text-xs text-surface-600 dark:text-neutral-400">
					{item.filename}:{annotation.line}
				</Text>
				<StaticCode
					code={annotation.code}
					colorScheme="email"
					highlight={{ light: tone.highlight, dark: tone.highlightDark }}
				/>
				<Text as="div" class={`mt-2 ${RICH_TEXT_CLASS}`}>
					<SanitizedHtml html={annotation.contentHtml} />
				</Text>
			{/each}
		{/if}
	{/each}

	{#if reviewUrl}
		<Section class="mt-6">
			<Button
				href={reviewUrl}
				class="rounded-lg bg-primary-500 px-4 py-2 font-sans text-sm font-medium text-surface-950"
			>
				{m.email_open_review()}
			</Button>
		</Section>
	{/if}
	{#if replyToEmail}
		<Text class="mt-6 mb-0 font-sans text-xs text-surface-700 dark:text-neutral-300">
			{m.email_reply_note({ email: replyToEmail })}
		</Text>
	{/if}
</Container>
