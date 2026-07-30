<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, fn } from 'storybook/test';
	import SaveToolbar from './SaveToolbar.svelte';
	import type { ManualSave, ManualSaveStatus } from '$lib/utils/manual-save.svelte';

	function state(
		status: ManualSaveStatus,
		{ dirty = false, saving = false }: { dirty?: boolean; saving?: boolean } = {}
	): ManualSave {
		return {
			status,
			dirty,
			saving,
			save: async () => true,
			discard: () => undefined
		} as ManualSave;
	}

	const states = [
		{ label: 'Clean', state: state('idle') },
		{ label: 'Unsaved', state: state('idle', { dirty: true }) },
		{ label: 'Saving', state: state('saving', { dirty: true, saving: true }) },
		{ label: 'Saved', state: state('saved') },
		{ label: 'Failed', state: state('error', { dirty: true }) }
	];
	const save = fn(async () => true);
	const discard = fn();
	const interactiveState = Object.assign(state('idle', { dirty: true }), { save, discard });

	const { Story } = defineMeta({
		title: 'Components/Save toolbar',
		component: SaveToolbar,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Navbar actions for forms that save manually. Review and document editors autosave, so they show the save-status indicator instead.'
				}
			}
		}
	});
</script>

<Story name="States" asChild>
	<div class="grid gap-3 rounded-xl border border-surface-300-700 bg-primary-200 p-4">
		{#each states as item (item.label)}
			<div class="grid grid-cols-[7rem_1fr] items-center gap-4">
				<span class="text-sm font-medium text-surface-900">{item.label}</span>
				<SaveToolbar state={item.state} />
			</div>
		{/each}
	</div>
</Story>

<Story
	name="Actions interaction"
	tags={['interactive']}
	asChild
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(canvas.getByRole('button', { name: 'Save changes' }));
		await expect(save).toHaveBeenCalledOnce();
		await userEvent.click(canvas.getByRole('button', { name: 'Discard' }));
		await expect(discard).toHaveBeenCalledOnce();
	}}
>
	<div class="rounded-xl border border-surface-300-700 bg-primary-200 p-4">
		<SaveToolbar state={interactiveState} />
	</div>
</Story>

<Story name="Invalid and locked" asChild>
	<div class="grid gap-4 rounded-xl border border-surface-300-700 bg-primary-200 p-4">
		<SaveToolbar state={state('idle', { dirty: true })} formValid={false} />
		<SaveToolbar state={state('idle', { dirty: true })} disabled />
	</div>
</Story>
