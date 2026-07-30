<script lang="ts">
	import { Switch } from '@skeletonlabs/skeleton-svelte';
	import FormField from '$lib/components/FormField.svelte';
	import { m } from '$lib/paraglide/messages';
	import CourseLanguageFields from '../LanguageFields.svelte';
	import type { NewCourseDraftState } from '../model/new-course-draft-state.svelte';

	let { state }: { state: NewCourseDraftState } = $props();
	const nameError = $derived(state.nameInvalid ? m.settings_new_course_name_required() : '');
	const slugError = $derived(
		state.slugValidation === 'required'
			? m.settings_new_course_slug_required()
			: state.slugValidation === 'format'
				? m.settings_new_course_slug_invalid()
				: state.slugValidation === 'reserved'
					? m.settings_new_course_slug_reserved()
					: ''
	);
</script>

<FormField id="new-course-name" label={m.settings_name_label()} error={nameError}>
	{#snippet children({ id, describedBy })}
		<input
			{id}
			class="input"
			bind:value={state.name}
			disabled={state.formDisabled}
			required
			aria-invalid={nameError ? 'true' : undefined}
			aria-describedby={describedBy}
		/>
	{/snippet}
</FormField>

<FormField id="new-course-slug" label={m.settings_slug_label()} error={slugError}>
	{#snippet children({ id, describedBy })}
		<input
			{id}
			class="input"
			bind:value={state.slug}
			disabled={state.formDisabled}
			required
			maxlength="100"
			aria-invalid={slugError ? 'true' : undefined}
			aria-describedby={describedBy}
		/>
	{/snippet}
</FormField>

<CourseLanguageFields
	idPrefix="new-course"
	languages={state.languages}
	disabled={state.formDisabled}
	onValueChange={(languages) => state.setLanguages(languages)}
/>

<Switch
	checked={state.listed}
	disabled={state.formDisabled}
	onCheckedChange={({ checked }) => (state.listed = checked)}
	class="w-full cursor-pointer rounded-xl border border-surface-300-700 px-3 py-2"
>
	<Switch.Label class="min-w-0 flex-1 text-sm">{m.settings_listed_label()}</Switch.Label>
	<Switch.Control class="shrink-0"><Switch.Thumb /></Switch.Control>
	<Switch.HiddenInput />
</Switch>
