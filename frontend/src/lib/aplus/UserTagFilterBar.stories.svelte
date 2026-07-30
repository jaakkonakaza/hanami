<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import UserTagFilterBar from './UserTagFilterBar.svelte';

	const tags = [
		{
			slug: 'en',
			name: 'English',
			description: 'English-language students',
			color: '#315c8c',
			fontWhite: true
		},
		{
			slug: 'fi',
			name: 'Finnish',
			description: 'Finnish-language students',
			color: '#f2c94c',
			fontWhite: false
		},
		{
			slug: 'cohort-a',
			name: 'Cohort A',
			description: 'Monday cohort',
			color: '#a8557f',
			fontWhite: true
		},
		{
			slug: 'needs-help',
			name: 'Needs help',
			description: 'Follow up with this student',
			color: '#e06c5f',
			fontWhite: false
		}
	];

	const { Story } = defineMeta({
		title: 'A+/User tag filter bar',
		component: UserTagFilterBar,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Canonical tag-filter composition for student lists and switchers. Base filters remain visible, active filters use pressed chips, and the shared combobox exposes only tags not already represented.'
				}
			}
		},
		args: { id: 'story-user-tag-filter', tags, onToggle: () => undefined }
	});
</script>

<Story name="Single active filter" args={{ baseSlugs: ['en', 'fi'], activeSlugs: ['cohort-a'] }} />
<Story name="Base filters only" args={{ baseSlugs: ['en', 'fi'], activeSlugs: [] }} />
<Story
	name="Multiple active filters"
	args={{ baseSlugs: ['en'], activeSlugs: ['cohort-a', 'needs-help'] }}
/>
<Story
	name="Unavailable saved filter"
	args={{ baseSlugs: ['en'], activeSlugs: ['archived-cohort'] }}
/>
