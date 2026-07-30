<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { DownloadData } from '$lib/files/models';
	import FilePreviewUnavailable from './FilePreviewUnavailable.svelte';

	const fileDownload: DownloadData = {
		aplusUrl: 'https://plus.cs.aalto.fi/submissions/42/files/report.pdf',
		source: 'file'
	};
	const archiveDownload: DownloadData = {
		aplusUrl: 'https://plus.cs.aalto.fi/submissions/42/archive',
		source: 'archive'
	};

	const { Story } = defineMeta({
		title: 'Files/File preview unavailable',
		component: FilePreviewUnavailable,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Download sources" asChild>
	<div
		class="grid w-[36rem] max-w-[90vw] divide-y divide-surface-300-700 overflow-hidden rounded-xl border border-surface-300-700 bg-surface-50-950"
	>
		<FilePreviewUnavailable download={fileDownload} filename="report.pdf" />
		<FilePreviewUnavailable download={archiveDownload} filename="large-dataset.csv" />
	</div>
</Story>
