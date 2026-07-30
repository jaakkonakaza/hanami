<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { AplusUserTag } from './user-tags';
	import UserTag from './UserTag.svelte';
	import UserTagDot from './UserTagDot.svelte';

	const tags: AplusUserTag[] = [
		{
			slug: 'needs-support',
			name: 'Needs support',
			description: 'The student has requested additional support.',
			color: '#f3c969',
			fontWhite: false
		},
		{
			slug: 'extension',
			name: 'Extension',
			description: 'The student has an approved deadline extension.',
			color: '#315c8c',
			fontWhite: true
		}
	];

	const { Story } = defineMeta({
		title: 'A+/User tag',
		component: UserTag,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid gap-4">
		<div class="flex flex-wrap items-center gap-2">
			{#each tags as tag (tag.slug)}
				<UserTag {tag} />
				<UserTag {tag} appearance="outlined" />
			{/each}
		</div>
		<div class="flex items-center gap-3">
			{#each tags as tag (tag.slug)}
				<span class="flex items-center gap-1.5 text-sm"><UserTagDot {tag} />{tag.name}</span>
			{/each}
			<span class="flex items-center gap-1.5 text-sm"><UserTagDot />Fallback</span>
		</div>
	</div>
</Story>
