<script lang="ts">
	import StudentFeedbackInspector from './StudentFeedbackInspector.svelte';

	const files = [
		{ key: '1/module/src%2Fmain.ts@100:500', commentCount: 2 },
		{ key: '1/module/src%2Futils.ts@100:500', commentCount: 1 }
	];
	let activeFileKey = $state(files[0].key);
</script>

{#snippet document()}
	<p data-testid="active-file">{activeFileKey}</p>
{/snippet}

<div class="h-[40rem]">
	<StudentFeedbackInspector
		{files}
		{activeFileKey}
		onFileActivate={(key) => (activeFileKey = key)}
		{document}
		persistenceKey="student-feedback-test"
	/>
</div>
