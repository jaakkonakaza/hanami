<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import AplusFeedbackDialog from '$lib/aplus/AplusFeedbackDialog.svelte';

	const { Story } = defineMeta({
		title: 'Review/A+ submission feedback',
		component: AplusFeedbackDialog,
		tags: ['autodocs', 'visual'],
		parameters: {
			layout: 'fullscreen',
			docs: {
				description: {
					component:
						'A+ or an exercise grader sends this feedback for a submission. Hanami shows it during review and sends a separate grading assessment back to A+.'
				}
			}
		}
	});
</script>

<Story name="Feedback" asChild>
	<AplusFeedbackDialog
		filename="main.py"
		feedback={`
			<h2>Automatic checks</h2>
			<p>All 18 tests passed.</p>
			<pre>pytest -q\n18 passed</pre>
		`}
		href="https://plus.cs.aalto.fi/submissions/42"
		onclose={() => undefined}
	/>
</Story>

<Story name="Empty" asChild>
	<AplusFeedbackDialog
		filename="report.pdf"
		feedback=""
		href="https://plus.cs.aalto.fi/submissions/42"
		onclose={() => undefined}
	/>
</Story>
