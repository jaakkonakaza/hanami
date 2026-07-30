<script lang="ts">
	import BoldIcon from '@lucide/svelte/icons/bold';
	import CodeXmlIcon from '@lucide/svelte/icons/code-xml';
	import Heading1Icon from '@lucide/svelte/icons/heading-1';
	import Heading2Icon from '@lucide/svelte/icons/heading-2';
	import ItalicIcon from '@lucide/svelte/icons/italic';
	import LinkIcon from '@lucide/svelte/icons/link';
	import PilcrowIcon from '@lucide/svelte/icons/pilcrow';
	import SigmaIcon from '@lucide/svelte/icons/sigma';
	import SquareCodeIcon from '@lucide/svelte/icons/square-code';
	import { SegmentedControl, ToggleGroup } from '@skeletonlabs/skeleton-svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import TonePicker from '$lib/annotations/TonePicker.svelte';
	import type { AnnotationTone } from '$lib/annotations/models';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';
	import EditorActionsMenu from './EditorActionsMenu.svelte';
	import { editorToolbarButtonClass, type EditorAlignment } from './editor-toolbar';

	type Props = {
		active: boolean;
		formattingEnabled: boolean;
		actionsOpen: boolean;
		menuOpen: boolean;
		menuTrigger: HTMLButtonElement | null;
		toneOpen: boolean;
		alignment: EditorAlignment;
		formats: string[];
		onAlignmentChange: (value: EditorAlignment) => void;
		onFormatsChange: (value: string[]) => void;
		onOpenLink: () => void;
		onInsertMath: () => void;
		staffOnly: boolean;
		allowStaffOnly: boolean;
		onToggleStaffOnly: () => void;
		onCopyLink?: () => void | Promise<void>;
		onMove?: () => void;
		onDelete: () => void;
		toneValue?: AnnotationTone;
		toneChoices?: readonly AnnotationTone[];
		toneMeaning: 'grading' | 'decorative';
		onToneChange?: (tone: AnnotationTone) => void;
	};

	let {
		active,
		formattingEnabled,
		actionsOpen,
		menuOpen = $bindable(),
		menuTrigger = $bindable(),
		toneOpen = $bindable(),
		alignment,
		formats,
		onAlignmentChange,
		onFormatsChange,
		onOpenLink,
		onInsertMath,
		staffOnly,
		allowStaffOnly,
		onToggleStaffOnly,
		onCopyLink,
		onMove,
		onDelete,
		toneValue,
		toneChoices,
		toneMeaning,
		onToneChange
	}: Props = $props();
	let overflowLevel = $state(0);

	function toolbarAttachment(node: HTMLElement) {
		const observer = new ResizeObserver(([entry]) => {
			const width = entry?.contentRect.width ?? node.clientWidth;
			overflowLevel = width < 180 ? 3 : width < 270 ? 2 : 0;
		});
		observer.observe(node);
		return () => observer.disconnect();
	}

	function toggleFormat(value: string): void {
		onFormatsChange(
			formats.includes(value) ? formats.filter((format) => format !== value) : [...formats, value]
		);
	}

	const alignmentButtonClass = cn(
		editorToolbarButtonClass,
		'relative z-10 data-[state=checked]:text-surface-50-950 data-[state=checked]:hover:bg-transparent!'
	);
</script>

{#snippet formatActions()}
	{#if overflowLevel >= 3}
		<AppMenuItem onclick={() => onAlignmentChange('heading1')} class="flex items-center gap-2">
			<Heading1Icon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_heading1()}
		</AppMenuItem>
		<AppMenuItem onclick={() => onAlignmentChange('heading2')} class="flex items-center gap-2">
			<Heading2Icon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_heading2()}
		</AppMenuItem>
		<AppMenuItem onclick={() => onAlignmentChange('paragraph')} class="flex items-center gap-2">
			<PilcrowIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_paragraph()}
		</AppMenuItem>
		<AppMenuItem onclick={() => onAlignmentChange('code-block')} class="flex items-center gap-2">
			<SquareCodeIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_code_block()}
		</AppMenuItem>
	{/if}
	{#if overflowLevel >= 2}
		{#if overflowLevel >= 3}<hr class="my-1 border-surface-300-700" />{/if}
		<AppMenuItem onclick={() => toggleFormat('bold')} class="flex items-center gap-2">
			<BoldIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_bold()}
		</AppMenuItem>
		<AppMenuItem onclick={() => toggleFormat('italic')} class="flex items-center gap-2">
			<ItalicIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_italic()}
		</AppMenuItem>
		<AppMenuItem onclick={() => toggleFormat('code')} class="flex items-center gap-2">
			<CodeXmlIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_inline_code()}
		</AppMenuItem>
		<AppMenuItem onclick={onOpenLink} class="flex items-center gap-2">
			<LinkIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_add_link()}
		</AppMenuItem>
	{/if}
	{#if overflowLevel >= 2 && alignment !== 'code-block'}
		<AppMenuItem onclick={onInsertMath} class="flex items-center gap-2">
			<SigmaIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_math()}
		</AppMenuItem>
	{/if}
{/snippet}

<div data-editor-toolbar {@attach toolbarAttachment} class="overflow-hidden">
	<div class="min-h-0 overflow-hidden">
		<div
			role="toolbar"
			aria-label={m.editor_toolbar_label()}
			tabindex={-1}
			onmousedown={(event) => {
				const target = event.target as HTMLElement;
				if (!target.closest('input, [contenteditable]')) event.preventDefault();
			}}
			class={cn(
				'editor-toolbar mx-[2px] flex -translate-y-1 items-center gap-0.5 overflow-hidden rounded-md p-[2px] text-surface-700 opacity-0 motion-reduce:translate-y-0 max-sm:mx-0 max-sm:p-0 dark:text-surface-200',
				'group-focus-within:translate-y-0 group-focus-within:opacity-100 group-hover/comment:translate-y-0 group-hover/comment:opacity-100',
				'pointer-events-none group-focus-within:pointer-events-auto group-hover/comment:pointer-events-auto',
				actionsOpen && 'pointer-events-auto translate-y-0 opacity-100',
				!active && 'pointer-events-none!'
			)}
		>
			<SegmentedControl
				class={!formattingEnabled || overflowLevel >= 3 ? 'hidden' : undefined}
				value={alignment}
				onValueChange={(details) => onAlignmentChange(details.value as EditorAlignment)}
			>
				<SegmentedControl.Control
					class="relative min-h-6 gap-0.5 border-0 bg-transparent p-0 shadow-none"
				>
					<SegmentedControl.Indicator
						class="pointer-events-none h-[var(--height)] w-[var(--width)] rounded-md bg-surface-950-50 shadow-sm transition-[left,top,width,height]! duration-[var(--comment-editor-motion-duration)]! ease-[var(--comment-editor-motion-easing)]! motion-reduce:transition-none! motion-reduce:duration-0!"
					/>
					<SegmentedControl.Item value="heading1" class={alignmentButtonClass}>
						<SegmentedControl.ItemText>
							<Heading1Icon class="size-4" />
							<span class="sr-only">{m.editor_heading1()}</span>
						</SegmentedControl.ItemText>
						<SegmentedControl.ItemHiddenInput />
					</SegmentedControl.Item>
					<SegmentedControl.Item value="heading2" class={alignmentButtonClass}>
						<SegmentedControl.ItemText>
							<Heading2Icon class="size-4" />
							<span class="sr-only">{m.editor_heading2()}</span>
						</SegmentedControl.ItemText>
						<SegmentedControl.ItemHiddenInput />
					</SegmentedControl.Item>
					<SegmentedControl.Item value="paragraph" class={alignmentButtonClass}>
						<SegmentedControl.ItemText>
							<PilcrowIcon class="size-4" />
							<span class="sr-only">{m.editor_paragraph()}</span>
						</SegmentedControl.ItemText>
						<SegmentedControl.ItemHiddenInput />
					</SegmentedControl.Item>
					<SegmentedControl.Item value="code-block" class={alignmentButtonClass}>
						<SegmentedControl.ItemText>
							<SquareCodeIcon class="size-4" />
							<span class="sr-only">{m.editor_code_block()}</span>
						</SegmentedControl.ItemText>
						<SegmentedControl.ItemHiddenInput />
					</SegmentedControl.Item>
				</SegmentedControl.Control>
			</SegmentedControl>
			<span
				data-editor-toolbar-divider
				aria-hidden="true"
				class={!formattingEnabled || overflowLevel >= 2
					? 'hidden'
					: 'mx-1 h-4 w-px shrink-0 bg-surface-300-700'}
			></span>
			<div
				class={cn(
					'flex min-h-6 items-center gap-0.5 overflow-visible border-0 bg-transparent p-0 shadow-none',
					(!formattingEnabled || overflowLevel >= 2) && 'hidden'
				)}
			>
				<ToggleGroup
					class="min-h-6 gap-0.5 overflow-visible border-0 bg-transparent p-0 shadow-none"
					value={formats}
					onValueChange={(details) => onFormatsChange(details.value)}
					multiple
				>
					<ToggleGroup.Item
						value="bold"
						aria-label={m.editor_bold()}
						class={editorToolbarButtonClass}
					>
						<BoldIcon class="size-4" />
					</ToggleGroup.Item>
					<ToggleGroup.Item
						value="italic"
						aria-label={m.editor_italic()}
						class={editorToolbarButtonClass}
					>
						<ItalicIcon class="size-4" />
					</ToggleGroup.Item>
					<ToggleGroup.Item
						value="code"
						aria-label={m.editor_inline_code()}
						class={editorToolbarButtonClass}
					>
						<CodeXmlIcon class="size-4" />
					</ToggleGroup.Item>
					<ToggleGroup.Item
						value="link"
						aria-label={m.editor_add_link()}
						class={editorToolbarButtonClass}
						onclick={onOpenLink}
					>
						<LinkIcon class="size-4" />
					</ToggleGroup.Item>
				</ToggleGroup>
				<button
					type="button"
					data-editor-math
					class={cn(
						editorToolbarButtonClass,
						'text-surface-700-200 disabled:cursor-not-allowed disabled:opacity-50'
					)}
					disabled={alignment === 'code-block'}
					aria-label={m.editor_math()}
					title={m.editor_math()}
					onclick={onInsertMath}
				>
					<SigmaIcon class="size-4" aria-hidden="true" />
				</button>
			</div>
			<div class="ml-auto flex shrink-0 items-center gap-0.5">
				{#if toneValue !== undefined && onToneChange}
					<TonePicker
						bind:open={toneOpen}
						value={toneValue}
						choices={toneChoices}
						meaning={toneMeaning}
						onchange={onToneChange}
						class={editorToolbarButtonClass}
					/>
				{/if}
				<EditorActionsMenu
					bind:open={menuOpen}
					bind:triggerElement={menuTrigger}
					{staffOnly}
					{allowStaffOnly}
					{onToggleStaffOnly}
					{onCopyLink}
					{onMove}
					{onDelete}
					formatActions={formattingEnabled && overflowLevel >= 2 ? formatActions : undefined}
				/>
			</div>
		</div>
	</div>
</div>

<style>
	[data-editor-toolbar] {
		height: calc(
			var(--comment-editor-toolbar-space, 2rem) - var(--comment-editor-padding-block, 1rem) -
				var(--comment-editor-padding-block, 1rem)
		);
	}

	.editor-toolbar {
		transition:
			opacity var(--comment-editor-motion-duration) var(--comment-editor-motion-easing),
			translate var(--comment-editor-motion-duration) var(--comment-editor-motion-easing);
		scrollbar-width: none;
	}

	.editor-toolbar::-webkit-scrollbar {
		display: none;
	}
</style>
