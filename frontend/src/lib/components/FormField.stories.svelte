<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import FormField from './FormField.svelte';

	const { Story } = defineMeta({
		title: 'Components/Form field',
		component: FormField,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-96 max-w-[90vw] gap-5">
		<FormField id="course-name" label="Course name" hint="Shown to teachers and assistants.">
			{#snippet children({ id, describedBy })}
				<input
					{id}
					aria-describedby={describedBy}
					class="input w-full bg-surface-50-950 px-3 py-2"
					value="Programming 1"
				/>
			{/snippet}
		</FormField>
		<FormField id="course-code" label="Course code" error="Use letters, numbers, and hyphens only.">
			{#snippet children({ id, describedBy })}
				<input
					{id}
					aria-describedby={describedBy}
					aria-invalid="true"
					class="input w-full bg-surface-50-950 px-3 py-2"
					value="Programming 1!"
				/>
			{/snippet}
		</FormField>
	</div>
</Story>
