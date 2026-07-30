<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { RenderedEmailItem } from './types';
	import FeedbackContent from './FeedbackContent.svelte';
	import { serverSanitizedHtml } from '$lib/html/sanitized-html';

	const items: RenderedEmailItem[] = [
		{
			type: 'comment',
			contentHtml: serverSanitizedHtml(
				'<p><strong>The traversal is easy to follow.</strong> You also covered the empty-graph case.</p><p>The expected complexity is <span class="katex">O((V + E) log V)</span>.</p>'
			)
		},
		{
			type: 'file',
			filename: 'src/pathfinding.py',
			assignmentName: 'Pathfinding assignment',
			annotations: [
				{
					line: 12,
					tone: 'good',
					contentHtml: serverSanitizedHtml(
						'<p>The early return makes the empty-input behavior explicit.</p>'
					),
					code: {
						lines: [
							{
								line: 11,
								tokens: [
									{
										text: 'if ',
										color: '#cf222e',
										colorDark: '#ff7b72',
										highlighted: false
									},
									{
										text: 'not graph:',
										color: '#24292f',
										colorDark: '#c9d1d9',
										highlighted: false
									}
								]
							},
							{
								line: 12,
								tokens: [
									{
										text: '    return {}',
										color: '#24292f',
										colorDark: '#c9d1d9',
										highlighted: true
									}
								]
							}
						]
					}
				},
				{
					line: 27,
					tone: 'improve',
					contentHtml: serverSanitizedHtml(
						'<p>Set the distance before adding the node. Then every queued node already has a value when the loop reaches it.</p>'
					),
					code: {
						lines: [
							{
								line: 27,
								tokens: [
									{
										text: 'queue.add(next_node)',
										color: '#24292f',
										colorDark: '#c9d1d9',
										highlighted: true
									}
								]
							}
						]
					}
				}
			]
		}
	];

	const { Story } = defineMeta({
		title: 'Review/Feedback email',
		component: FeedbackContent,
		tags: ['autodocs', 'visual'],
		parameters: {
			layout: 'padded',
			docs: {
				description: {
					component:
						'This story renders FeedbackContent, the same email body used for previews and sent messages. Renderer tests and Mailpit check the serialized HTML and email-client CSS.'
				}
			}
		},
		args: {
			title: 'Pathfinding assignment feedback',
			graderName: 'Taylor Teaching Assistant',
			replyToEmail: 'taylor@example.test',
			items,
			reviewUrl: 'https://hanami.example/review/pathfinding'
		}
	});
</script>

<Story name="Complete review" />

<Story
	name="Without file annotations"
	args={{
		items: [
			{
				type: 'comment',
				contentHtml: serverSanitizedHtml(
					'<p>The conclusion matches the benchmark data, and the report gets there without repeating the setup.</p>'
				)
			}
		]
	}}
/>
