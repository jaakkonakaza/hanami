<script lang="ts">
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import { untrack, type Snippet } from 'svelte';
	import ThreePanelWorkspace from '$lib/workspace/ThreePanelWorkspace.svelte';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';
	import type { DividerJunction } from '$lib/components/divider-junction.svelte';
	import { m } from '$lib/paraglide/messages';
	import { mobileBarContainer, mobileBarGrowPill, mobileBarRow } from '$lib/review/mobile-bar';
	import StudentInspectorFileList, {
		type StudentInspectorFile
	} from './StudentInspectorFileList.svelte';

	let {
		files,
		activeFileKey,
		onFileActivate,
		document,
		persistenceKey
	}: {
		files: StudentInspectorFile[];
		activeFileKey?: string;
		onFileActivate: (key: string) => void;
		document: Snippet;
		persistenceKey: string;
	} = $props();

	let libraryOpen = $state(untrack(() => files.length > 0));
	let sheetOpen = $state(false);

	function activateFile(key: string) {
		sheetOpen = false;
		onFileActivate(key);
	}
</script>

{#snippet library(_junction: DividerJunction)}
	<StudentInspectorFileList {files} {activeFileKey} onFileActivate={activateFile} />
{/snippet}

{#snippet libraryTools()}
	<ToolRailButton
		icon={FolderTreeIcon}
		label={m.pages_files_title()}
		pressed={libraryOpen}
		data-student-files-toggle
		onclick={() => (libraryOpen = !libraryOpen)}
	/>
{/snippet}

{#snippet mobileBar()}
	<nav aria-label={m.pages_files_title()} class={mobileBarContainer}>
		<div class={mobileBarRow}>
			<button
				type="button"
				data-student-files-mobile
				onclick={() => (sheetOpen = true)}
				class={mobileBarGrowPill}
			>
				<FolderTreeIcon class="size-4 shrink-0" aria-hidden="true" />
				{m.pages_files_title()}
				<span class="font-display text-xs text-surface-800-200">{files.length}</span>
			</button>
		</div>
	</nav>
{/snippet}

<ThreePanelWorkspace
	{library}
	libraryTools={files.length > 0 ? libraryTools : undefined}
	{document}
	bar={files.length > 0 ? mobileBar : undefined}
	bind:sheetOpen
	bind:libraryOpen
	sheetTitle={m.pages_files_title()}
	initialLeftPercent={22}
	{persistenceKey}
/>
