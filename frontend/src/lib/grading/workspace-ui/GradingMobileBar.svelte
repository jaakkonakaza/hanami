<script lang="ts">
	import ClipboardListIcon from '@lucide/svelte/icons/clipboard-list';
	import FolderIcon from '@lucide/svelte/icons/folder';
	import { m } from '$lib/paraglide/messages';
	import {
		mobileBarContainer,
		mobileBarGrowPill,
		mobileBarPrimaryColor,
		mobileBarRow
	} from '$lib/review/mobile-bar';
	import { cn } from '$lib/utils/tailwind';

	let { onFiles, onRubric }: { onFiles: () => void; onRubric: () => void } = $props();
</script>

<div class={mobileBarContainer}>
	<div class={mobileBarRow}>
		<button type="button" onclick={onFiles} class={mobileBarGrowPill}>
			<FolderIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.pages_files_title()}
		</button>
		<button
			type="button"
			onclick={onRubric}
			class={cn(
				'flex min-h-11 grow items-center justify-center gap-2 rounded-full px-4 text-sm font-medium',
				mobileBarPrimaryColor
			)}
		>
			<ClipboardListIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.pages_rubric_button()}
		</button>
	</div>
</div>
