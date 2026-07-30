<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CodeEditorStoryHarness from './CodeEditorStoryHarness.svelte';

	const json = `{
  "name": "Programming 1",
  "languages": ["en", "fi"],
  "listed": true
}`;

	const csv = `email;languages;feedbackTags;gradingTags
teacher@example.test;en,fi;group-a;group-a
`;

	const { Story } = defineMeta({
		title: 'Editor/Code editor',
		component: CodeEditorStoryHarness,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'CodeMirror configuration editor with JSON syntax highlighting and inline diagnostics. The surrounding domain component owns validation and persistence.'
				}
			}
		},
		args: {
			initialCode: json,
			initialLanguage: 'json',
			languages: ['json', 'csv']
		}
	});
</script>

<Story name="JSON settings" />
<Story
	name="Graders CSV"
	args={{
		initialCode: csv,
		initialLanguage: 'csv',
		languages: ['json', 'csv']
	}}
/>
