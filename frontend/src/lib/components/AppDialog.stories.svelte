<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import InfoIcon from '@lucide/svelte/icons/info';
	import { expect, screen, waitFor } from 'storybook/test';
	import AppDialog from './AppDialog.svelte';
	import AppDialogStoryHarness from './AppDialogStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Components/App dialog',
		component: AppDialog,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Open" asChild>
	<AppDialog
		title="Submission details"
		description="Check the selected file and submission time before continuing."
		showClose
		onclose={() => undefined}
		bodyClass="space-y-4 p-5"
		footerClass="flex justify-end gap-2"
	>
		{#snippet icon()}<InfoIcon class="size-4" aria-hidden="true" />{/snippet}
		<div class="rounded-xl border border-surface-300-700 bg-surface-100-900 p-4 text-sm">
			<p class="font-medium">Programming assignment 3</p>
			<p class="mt-1 text-surface-600-400">Submitted by Ada Lovelace at 14:32.</p>
		</div>
		{#snippet footer()}
			<button type="button" class="btn preset-tonal">Cancel</button>
			<button type="button" class="btn preset-filled-primary-500">Continue</button>
		{/snippet}
	</AppDialog>
</Story>

<Story
	name="Focus return interaction"
	tags={['interactive']}
	asChild
	play={async ({ canvas, userEvent }) => {
		const trigger = canvas.getByRole('button', { name: 'Open dialog' });
		await userEvent.click(trigger);
		await expect(screen.getByRole('dialog', { name: 'Submission details' })).toBeVisible();
		await userEvent.click(screen.getByRole('button', { name: 'Close' }));
		await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
		await expect(trigger).toHaveFocus();
	}}
>
	<AppDialogStoryHarness />
</Story>
