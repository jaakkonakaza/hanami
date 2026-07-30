<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { AplusUserTag } from '$lib/aplus/user-tags';
	import TagVisibilityToggleList from './TagVisibilityToggleList.svelte';

	const tags: AplusUserTag[] = [
		{
			slug: 'extension',
			name: 'Extension',
			description: 'Approved deadline extension',
			color: '#315c8c',
			fontWhite: true
		},
		{
			slug: 'needs-support',
			name: 'Needs support',
			description: 'Student requested additional support',
			color: '#f3c969',
			fontWhite: false
		},
		{
			slug: 'exchange',
			name: 'Exchange student',
			description: 'Visiting exchange student',
			color: '#4f7c62',
			fontWhite: true
		}
	];

	const { Story } = defineMeta({
		title: 'Course/Tag visibility toggle list',
		component: TagVisibilityToggleList,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Mixed visibility" asChild>
	<div
		class="w-[34rem] max-w-[90vw] rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<TagVisibilityToggleList
			{tags}
			value={['extension', 'needs-support']}
			enableLabel={(name) => `Show ${name}`}
			disableLabel={(name) => `Hide ${name}`}
		/>
	</div>
</Story>
