<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CodeBlockSkeleton from './CodeBlockSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Files/Code block skeleton',
		component: CodeBlockSkeleton,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Default" asChild>
	<div class="w-[48rem] max-w-[95vw] overflow-hidden rounded-xl border border-surface-300-700">
		<CodeBlockSkeleton lines={14} />
	</div>
</Story>
