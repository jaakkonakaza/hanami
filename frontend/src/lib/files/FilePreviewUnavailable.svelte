<script lang="ts">
	import DownloadIcon from '@lucide/svelte/icons/download';
	import { m } from '$lib/paraglide/messages';
	import type { DownloadData } from '$lib/files/models';

	let { download, filename }: { download: DownloadData; filename: string } = $props();
</script>

<div class="flex flex-col items-start gap-3 p-4 text-sm text-surface-600-400">
	<p>{m.review_file_too_large()}</p>
	<a
		href={download.aplusUrl}
		target="_blank"
		rel="noopener noreferrer"
		class="btn preset-outlined-surface-300-700 btn-sm"
	>
		<DownloadIcon class="size-4" aria-hidden="true" />
		{download.source === 'archive'
			? m.review_download_source_archive()
			: m.review_download_file({ filename })}
	</a>
</div>
