<script lang="ts">
	import FileCodeIcon from '@lucide/svelte/icons/file-code-2';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import TrashIcon from '@lucide/svelte/icons/trash-2';
	import WorkspacePanelHeader from '$lib/workspace/WorkspacePanelHeader.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { CodeQuestionFileManifest } from './model';
	import { CODE_QUESTION_MAX_FILES } from './constants';

	let {
		files,
		selectedFileId,
		annotationCounts,
		editable,
		adding,
		addError,
		onAdd,
		onSelect,
		onRemove
	}: {
		files: CodeQuestionFileManifest[];
		selectedFileId: string;
		annotationCounts: Record<string, number>;
		editable: boolean;
		adding: boolean;
		addError?: string;
		onAdd: () => void;
		onSelect: (fileId: string) => void;
		onRemove: (file: CodeQuestionFileManifest) => void;
	} = $props();
</script>

<aside class="h-full overflow-y-auto overscroll-y-contain bg-surface-50-950 p-3">
	{#snippet actions()}
		{#if editable}
			<button
				type="button"
				class="btn preset-tonal btn-sm"
				disabled={adding || files.length >= CODE_QUESTION_MAX_FILES}
				onclick={onAdd}
			>
				{#if adding}
					<LoaderIcon class="size-4 animate-spin" />
				{:else}
					<PlusIcon class="size-4" />
				{/if}
				<span>{m.code_questions_add_files()}</span>
			</button>
		{/if}
	{/snippet}
	<WorkspacePanelHeader title={m.code_questions_files()} {actions} class="mb-3 px-2" />
	{#if addError}
		<p class="mb-3 px-2 text-xs text-error-700-300" role="alert">{addError}</p>
	{/if}
	<nav aria-label={m.code_questions_files()}>
		<ul class="space-y-1">
			{#each files as file (file.id)}
				<li class="flex items-center gap-1">
					<button
						type="button"
						data-code-question-file={file.id}
						class={[
							'flex min-w-0 flex-1 items-center gap-2 rounded-md px-2 py-2 text-left text-sm',
							selectedFileId === file.id
								? 'bg-primary-100-900 text-primary-900-100'
								: 'text-surface-800-200 hover:bg-surface-100-900'
						]}
						onclick={() => onSelect(file.id)}
					>
						<FileCodeIcon class="size-4 shrink-0" />
						<span class="truncate font-mono text-xs">{file.path}</span>
						{#if annotationCounts[file.id] > 0}
							<span class="ml-auto badge preset-tonal">{annotationCounts[file.id]}</span>
						{/if}
					</button>
					{#if editable}
						<button
							type="button"
							class="touch-target btn-icon shrink-0 preset-tonal-error btn-icon-sm"
							disabled={files.length <= 1}
							aria-label={`${m.code_questions_remove_file()}: ${file.path}`}
							title={files.length <= 1
								? m.code_questions_keep_one_file()
								: m.code_questions_remove_file()}
							onclick={() => onRemove(file)}
						>
							<TrashIcon class="size-3.5" />
						</button>
					{/if}
				</li>
			{/each}
		</ul>
	</nav>
</aside>
