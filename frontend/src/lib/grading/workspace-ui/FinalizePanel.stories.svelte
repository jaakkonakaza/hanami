<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingPanelsStoryHarness from './GradingPanelsStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Finalize panel',
		component: GradingPanelsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Editable teacher" args={{ surface: 'finalize', variant: 'default' }} />
<Story name="Incomplete categories" args={{ surface: 'finalize', variant: 'incomplete' }} />
<Story name="Preview loading" args={{ surface: 'finalize', variant: 'loading' }} />
<Story name="Preview and send error" args={{ surface: 'finalize', variant: 'error' }} />
<Story name="Save before sending failed" args={{ surface: 'finalize', variant: 'save-error' }} />
<Story
	name="Published, reconciliation required"
	args={{ surface: 'finalize', variant: 'reconciliation-warning' }}
/>
<Story name="Sent" args={{ surface: 'finalize', variant: 'sent' }} />
<Story name="Revision conflict" args={{ surface: 'finalize', variant: 'conflict' }} />
<Story
	name="Publication reconciliation"
	args={{ surface: 'finalize', variant: 'sending-conflict' }}
/>
<Story name="Locked" args={{ surface: 'finalize', variant: 'locked' }} />
<Story name="Group submission" args={{ surface: 'finalize', variant: 'group' }} />
