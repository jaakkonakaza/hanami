<script lang="ts">
	import ArrowLeftIcon from '@lucide/svelte/icons/arrow-left';
	import UploadIcon from '@lucide/svelte/icons/upload';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import { createCodeQuestion } from '$lib/code-questions/code-questions.remote';
	import {
		CODE_QUESTION_DEFAULT_RETENTION_DAYS,
		CODE_QUESTION_MAX_TITLE_CHARS
	} from '$lib/code-questions/constants';
	import Alert from '$lib/components/Alert.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';
	import { btnPrimary } from '$lib/utils/tailwind';

	let { data } = $props();
	const { courseId, courseSlug, title, retentionDays, files } = createCodeQuestion.fields;
</script>

<svelte:head>
	<title>{pageTitle(m.code_questions_new(), data.course.name)}</title>
</svelte:head>

<div class="mx-auto w-full max-w-4xl space-y-10 p-6 md:p-10">
	<a
		class="inline-flex items-center gap-1 text-sm text-surface-700-300 hover:text-primary-600"
		href={`/${data.course.slug}/code-questions`}
	>
		<ArrowLeftIcon class="size-4" />
		{m.code_questions_back()}
	</a>

	<header class="space-y-1">
		<h2 class="text-2xl font-semibold text-surface-950-50">
			{m.code_questions_upload_title()}
		</h2>
		<p class="text-sm text-surface-700-300">{m.code_questions_upload_body()}</p>
	</header>

	<form
		{...createCodeQuestion}
		enctype="multipart/form-data"
		class="space-y-5 rounded-lg border border-surface-300-700 bg-surface-50-950 p-5 shadow-sm"
	>
		<input {...courseId.as('hidden', data.course.id)} />
		<input {...courseSlug.as('hidden', data.course.slug)} />

		{#if (createCodeQuestion.fields.issues() ?? []).length > 0}
			<Alert tone="error">
				{#each createCodeQuestion.fields.issues() ?? [] as issue (issue.message)}
					<p>{issue.message}</p>
				{/each}
			</Alert>
		{/if}

		<FormField
			id="code-question-title"
			label={m.code_questions_request_title()}
			error={title.issues()?.[0]?.message}
		>
			{#snippet children({ id, describedBy })}
				<input
					{...title.as('text')}
					{id}
					aria-describedby={describedBy}
					class="input"
					placeholder={m.code_questions_request_title_placeholder()}
					maxlength={CODE_QUESTION_MAX_TITLE_CHARS}
					required
				/>
			{/snippet}
		</FormField>

		<FormField
			id="code-question-retention"
			label={m.code_questions_retention()}
			hint={m.code_questions_retention_hint()}
			error={retentionDays.issues()?.[0]?.message}
		>
			{#snippet children({ id, describedBy })}
				<select
					{...retentionDays.as('select', String(CODE_QUESTION_DEFAULT_RETENTION_DAYS))}
					{id}
					aria-describedby={describedBy}
					class="select"
				>
					<option value="1">{m.code_questions_retention_1()}</option>
					<option value="7">{m.code_questions_retention_7()}</option>
					<option value="30">{m.code_questions_retention_30()}</option>
					<option value="90">{m.code_questions_retention_90()}</option>
					<option value="180">{m.code_questions_retention_180()}</option>
				</select>
			{/snippet}
		</FormField>

		<FormField
			id="code-question-files"
			label={m.code_questions_choose_files()}
			hint={m.code_questions_upload_limits()}
			error={files.issues()?.[0]?.message}
		>
			{#snippet children({ id, describedBy })}
				<input
					{...files.as('file multiple')}
					{id}
					aria-describedby={describedBy}
					class="input"
					type="file"
					multiple
					required
				/>
			{/snippet}
		</FormField>

		<div class="flex justify-end">
			<button
				class={btnPrimary}
				type="submit"
				disabled={createCodeQuestion.pending > 0}
				aria-label={m.code_questions_create()}
			>
				{#if createCodeQuestion.pending > 0}
					<LoaderIcon class="size-4 animate-spin" />
				{:else}
					<UploadIcon class="size-4" />
				{/if}
				<span class="hidden min-[480px]:inline">{m.code_questions_create()}</span>
			</button>
		</div>
	</form>
</div>
