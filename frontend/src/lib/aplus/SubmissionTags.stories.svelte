<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import SubmissionTags from './SubmissionTags.svelte';

	const tags = ['late', 'resubmission', 'needs-review'];

	const { Story } = defineMeta({
		title: 'A+/Submission tags',
		component: SubmissionTags,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid max-w-[90vw] gap-5">
		<SubmissionTags {tags} />
		<SubmissionTags {tags} compact />
	</div>
</Story>
