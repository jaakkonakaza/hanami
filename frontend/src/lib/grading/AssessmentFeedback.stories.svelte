<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { AssessmentFeedbackView } from './assessment-feedback';
	import AssessmentFeedback from './AssessmentFeedback.svelte';
	import { serverSanitizedHtml } from '$lib/html/sanitized-html';

	const view: AssessmentFeedbackView = {
		numberLocale: 'en',
		unratedLabel: 'Not rated',
		generalFeedbackHtml: serverSanitizedHtml(
			'<p><strong>The parser is split into readable stages.</strong> The tests cover valid input and an empty token stream.</p>'
		),
		categories: [
			{
				title: 'Code quality',
				points: 3,
				maxPoints: 4,
				groups: [
					{
						tone: 'good',
						heading: 'Strengths',
						items: [
							{
								id: 'Feedback0001',
								tone: 'good',
								contentHtml: serverSanitizedHtml(
									'<p>Tokenization and parsing are separate, which keeps each function short.</p>'
								),
								code: null
							}
						]
					},
					{
						tone: 'improve',
						heading: 'Needs attention',
						items: [
							{
								id: 'Feedback0002',
								tone: 'improve',
								contentHtml: serverSanitizedHtml(
									'<p>Handle an empty token stream before reading the first token.</p>'
								),
								code: {
									filename: 'parser.py',
									line: 12,
									block: {
										lines: [
											{
												line: 12,
												tokens: [
													{
														text: 'return tokens[0]',
														color: '#24292e',
														colorDark: '#c9d1d9',
														highlighted: true
													}
												]
											}
										]
									}
								}
							}
						]
					}
				],
				commentHtml: serverSanitizedHtml(
					'<p>Extract the end-of-input check into a small helper.</p>'
				)
			}
		],
		uncategorized: [
			{
				tone: 'info',
				heading: 'Information',
				items: [
					{
						id: 'Feedback0003',
						tone: 'info',
						contentHtml: serverSanitizedHtml(
							'<p>This submission does not include the optional benchmark.</p>'
						),
						code: null
					}
				]
			}
		],
		total: { heading: 'Total', points: 8, maxPoints: 10 }
	};

	const { Story } = defineMeta({
		title: 'Grading/Assessment sent to A+',
		component: AssessmentFeedback,
		tags: ['autodocs', 'visual'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Hanami renders this rubric assessment and sends it to A+. It contains category scores, grouped comments, code excerpts, and the total.'
				}
			}
		}
	});
</script>

<Story name="Complete assessment" asChild>
	<section class="w-[48rem] max-w-[92vw]">
		<h2 class="sr-only">Assessment feedback</h2>
		<AssessmentFeedback {view} />
	</section>
</Story>
