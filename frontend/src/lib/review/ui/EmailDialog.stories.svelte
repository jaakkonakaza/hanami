<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, screen, waitFor, within } from 'storybook/test';
	import EmailDialogStoryHarness from './EmailDialogStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Email dialog',
		component: EmailDialogStoryHarness,
		tags: ['autodocs'],
		parameters: {
			layout: 'fullscreen',
			docs: {
				description: {
					component:
						'Dialog for previewing and sending a review email. The Feedback email story shows the message itself. This story covers preparation, revision conflicts, warnings, sending, and failures.'
				}
			}
		}
	});
</script>

<Story name="Rendered preview" args={{ variant: 'preview' }} />
<Story name="Preview failure" args={{ variant: 'preview-error' }} />
<Story name="Revision conflict" args={{ variant: 'conflict' }} />
<Story name="Orphaned annotation warning" args={{ variant: 'orphaned' }} />

<Story
	name="Send interaction"
	args={{ variant: 'preview' }}
	tags={['interactive']}
	play={async ({ userEvent }) => {
		const dialog = await screen.findByRole('dialog', { name: 'Email preview' });
		const send = within(dialog).getByRole('button', { name: 'Send email' });
		await waitFor(() => expect(send).toBeEnabled());
		await userEvent.click(send);
		await expect(await within(dialog).findByText('Sent to student@example.com')).toBeVisible();
	}}
/>
