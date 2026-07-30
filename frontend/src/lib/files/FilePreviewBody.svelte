<script lang="ts">
	import type { Snippet } from 'svelte';
	import ImagePreview from '$lib/files/ImagePreview.svelte';
	import FilePreviewUnavailable from '$lib/files/FilePreviewUnavailable.svelte';
	import type { DownloadData, ImageData } from '$lib/files/models';

	let {
		kind,
		filename,
		image,
		download,
		children
	}: {
		kind: 'code' | 'image' | 'download';
		filename: string;
		image?: ImageData;
		download?: DownloadData;
		children: Snippet;
	} = $props();
</script>

{#if kind === 'image'}
	<ImagePreview dataUrl={image?.dataUrl ?? null} aplusUrl={image?.aplusUrl} alt={filename} />
{:else if kind === 'download' && download}
	<FilePreviewUnavailable {download} {filename} />
{:else}
	{@render children()}
{/if}
