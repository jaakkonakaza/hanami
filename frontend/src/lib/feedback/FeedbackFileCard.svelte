<script lang="ts">
	import CodeBlock from '$lib/files/CodeBlock.svelte';
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import FileCardShell from '$lib/files/FileCardShell.svelte';
	import FilePreviewBody from '$lib/files/FilePreviewBody.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { Annotation } from '$lib/annotations/annotations';
	import type { DownloadData, ImageData } from '$lib/files/models';
	import type { LineData } from '$lib/files/highlight-model';
	import { untrack } from 'svelte';
	import { revealNearViewport } from '$lib/files/reveal-near-viewport';

	let {
		id,
		filename,
		annotations,
		code,
		kind = 'code',
		image,
		download,
		onShow,
		externalAnnotationIds = new Set<string>(),
		onAnnotationActivate,
		highlightedAnnotationId = null,
		defaultExpanded = true,
		loadImmediately = false
	}: {
		id?: string;
		filename: string;
		annotations: Annotation[];
		code: LineData | 'loading' | 'missing' | undefined;
		kind?: 'code' | 'image' | 'download';
		image?: ImageData;
		download?: DownloadData;
		onShow?: () => void;
		externalAnnotationIds?: ReadonlySet<string>;
		onAnnotationActivate?: (id: string) => void;
		highlightedAnnotationId?: string | null;
		defaultExpanded?: boolean;
		loadImmediately?: boolean;
	} = $props();

	let collapsed = $state(untrack(() => !defaultExpanded));

	function requestIfExpanded() {
		if (!collapsed && code === undefined) onShow?.();
	}

	function watchViewport(node: HTMLElement) {
		return revealNearViewport(node, requestIfExpanded, { immediate: loadImmediately });
	}
</script>

<div {@attach watchViewport}>
	<FileCardShell
		{id}
		{filename}
		heading="h2"
		{collapsed}
		onToggleCollapse={() => {
			collapsed = !collapsed;
			requestIfExpanded();
		}}
		loading={code === 'loading'}
		deferred={code === undefined}
	>
		{#snippet actions()}
			{#if annotations.length > 0}
				<CommentBadge count={annotations.length} />
			{/if}
		{/snippet}
		{#snippet body()}
			<FilePreviewBody {kind} {filename} {image} {download}>
				{#if code === 'missing'}
					<div class="p-4 text-sm text-surface-600-400">
						{m.feedback_code_unavailable()}
					</div>
				{:else if code !== undefined && code !== 'loading'}
					<CodeBlock
						lines={code}
						{annotations}
						annotatable={false}
						{externalAnnotationIds}
						{onAnnotationActivate}
						{highlightedAnnotationId}
					/>
				{/if}
			</FilePreviewBody>
		{/snippet}
	</FileCardShell>
</div>
