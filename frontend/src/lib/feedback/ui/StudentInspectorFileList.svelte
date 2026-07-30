<script lang="ts">
	import FileTree from '$lib/files/FileTree.svelte';
	import { buildGradingFileTree } from '$lib/grading/workspace-ui/grading-file-order';
	import { m } from '$lib/paraglide/messages';
	import WorkspacePanelHeader from '$lib/workspace/WorkspacePanelHeader.svelte';
	import { SvelteSet } from 'svelte/reactivity';

	export type StudentInspectorFile = {
		key: string;
		commentCount: number;
	};

	let {
		files,
		activeFileKey,
		onFileActivate
	}: {
		files: StudentInspectorFile[];
		activeFileKey?: string;
		onFileActivate: (key: string) => void;
	} = $props();

	const fileKeys = $derived(new Set(files.map((file) => file.key)));
	const fileTree = $derived(buildGradingFileTree(fileKeys));
	const commentCounts = $derived(
		new Map(
			files.filter((file) => file.commentCount > 0).map((file) => [file.key, file.commentCount])
		)
	);
	const expandedIds = new SvelteSet<string>();
</script>

<div class="pb-1">
	<WorkspacePanelHeader title={m.pages_files_title()} class="px-4 pt-2" />
	<FileTree
		{fileTree}
		{expandedIds}
		{commentCounts}
		activeId={activeFileKey}
		onExpandedChange={(_, next) => {
			expandedIds.clear();
			for (const id of next) expandedIds.add(id);
		}}
		onItemSelected={(id) => {
			if (fileKeys.has(id)) onFileActivate(id);
			else if (expandedIds.has(id)) expandedIds.delete(id);
			else expandedIds.add(id);
		}}
	/>
</div>
