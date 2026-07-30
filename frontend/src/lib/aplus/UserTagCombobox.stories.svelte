<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { AplusUserTag } from './user-tags';
	import UserTagCombobox from './UserTagCombobox.svelte';

	const tags: AplusUserTag[] = [
		{
			slug: 'english',
			name: 'English',
			description: 'Students submitting feedback in English',
			color: '#315c8c',
			fontWhite: true
		},
		{
			slug: 'finnish',
			name: 'Finnish',
			description: 'Students submitting feedback in Finnish',
			color: '#f3c969',
			fontWhite: false
		},
		{
			slug: 'extension',
			name: 'Extension',
			description: 'Approved deadline extension',
			color: '#4f7c62',
			fontWhite: true
		}
	];

	const { Story } = defineMeta({
		title: 'A+/User tag combobox',
		component: UserTagCombobox,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Selected tags" asChild>
	<div class="w-[32rem] max-w-[92vw]">
		<UserTagCombobox
			id="story-user-tags"
			label="Student tags"
			placeholder="Search tags"
			{tags}
			value={['english', 'extension']}
		/>
	</div>
</Story>
