<script lang="ts">
	import FormField from '$lib/components/FormField.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';
	import { m } from '$lib/paraglide/messages';

	let {
		idPrefix,
		courseConfigUrl,
		courseConfigUrlError,
		ltiLoginUrl,
		docsUrl = null,
		loading = false,
		disabled = false,
		onCourseConfigUrlChange
	}: {
		idPrefix: string;
		courseConfigUrl: string | null;
		courseConfigUrlError: string;
		ltiLoginUrl: string | null;
		docsUrl?: string | null;
		loading?: boolean;
		disabled?: boolean;
		onCourseConfigUrlChange: (value: string) => void;
	} = $props();

	const setupGuideUrl = $derived(
		docsUrl ? `${docsUrl.replace(/\/$/, '')}/administration/sign-in-lti/` : null
	);
</script>

<FormField
	id={`${idPrefix}-course-config-url`}
	label={m.settings_course_config_url_label()}
	error={courseConfigUrlError}
>
	{#snippet children({ id, describedBy })}
		<input
			{id}
			class="input"
			value={courseConfigUrl ?? ''}
			oninput={(event) => onCourseConfigUrlChange(event.currentTarget.value)}
			{disabled}
			aria-invalid={courseConfigUrlError ? 'true' : undefined}
			aria-describedby={describedBy}
		/>
	{/snippet}
</FormField>

<div class="rounded-xl border border-surface-300-700 p-3 text-sm text-surface-700-300">
	<p class="font-medium dark:text-surface-100">{m.settings_lti_label()}</p>
	<!-- One paragraph for every state, so the block keeps the text's line box while it loads. -->
	<p class="mt-1 break-all">
		{#if loading}
			<SkeletonBar
				as="span"
				class="inline-block h-3.5 w-48 max-w-full animate-pulse rounded align-middle"
				aria-hidden="true"
			/>
		{:else if ltiLoginUrl}
			{m.settings_lti_configured()}
		{:else}
			{m.settings_lti_not_configured()}
		{/if}
	</p>
	<!-- The guide is static documentation, so it can render while the course details load and the
	     card keeps its final height. -->
	{#if setupGuideUrl}
		<a
			href={setupGuideUrl}
			target="_blank"
			rel="noopener noreferrer"
			class="mt-2 inline-flex items-center gap-1 text-sm font-medium text-primary-900 hover:underline dark:text-primary-200"
		>
			{m.settings_lti_setup_guide()}
			<ExternalLinkIcon class="size-3.5" aria-hidden="true" />
		</a>
	{/if}
</div>
