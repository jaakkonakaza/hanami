<script lang="ts" module>
	import type { Snippet } from 'svelte';

	export type AnnotationRailEntry = {
		id: string;
		sourceContext?: string;
		focus?: (position?: 'start' | 'end') => void;
	};
</script>

<script lang="ts" generics="T extends AnnotationRailEntry">
	import { getAnnotationNavigation } from './annotation-navigation.svelte';
	import { interpolatedScrollTarget, type SourceAnchor } from './rail-scroll';
	import { cn } from '$lib/utils/tailwind';

	let {
		entries,
		label,
		empty,
		content,
		showLabel = true,
		compact = false,
		class: className
	}: {
		entries: T[];
		label: string;
		empty?: string;
		content: Snippet<[T]>;
		showLabel?: boolean;
		compact?: boolean;
		class?: string;
	} = $props();

	const navigation = getAnnotationNavigation();

	function entryAttachment(node: HTMLElement, entry: T) {
		return navigation.registerRailEntry(entry.id, {
			reveal: () => node.scrollIntoView({ block: 'nearest' }),
			focus: () => {
				if (entry?.focus) entry.focus();
				else node.focus();
			}
		});
	}

	function revealSource(entry: T) {
		return navigation.revealSource(entry.id);
	}

	function caretAtBoundary(target: EventTarget | null, direction: 'up' | 'down'): boolean {
		const element = target instanceof Element ? target : null;
		const editor = element?.closest<HTMLElement>('[contenteditable="true"]');
		if (!editor) return false;
		const selection = editor.ownerDocument.getSelection();
		if (!selection?.isCollapsed || selection.rangeCount === 0) return false;
		const range = selection.getRangeAt(0);
		if (!editor.contains(range.startContainer)) return false;
		const boundary = editor.ownerDocument.createRange();
		boundary.selectNodeContents(editor);
		if (direction === 'up') boundary.setEnd(range.startContainer, range.startOffset);
		else boundary.setStart(range.endContainer, range.endOffset);
		return (boundary.cloneContents().textContent ?? '').trim() === '';
	}

	function focusEntry(entry: T, position: 'start' | 'end', from: HTMLElement): void {
		void revealSource(entry);
		if (entry.focus) {
			entry.focus(position);
			return;
		}
		const list = from.closest('ol');
		list
			?.querySelector<HTMLElement>(`[data-annotation-rail-entry="${CSS.escape(entry.id)}"] button`)
			?.focus();
	}

	/** Scroll offset that puts each anchored entry level with its annotation, interpolated between
	 *  the two anchors so the rail glides instead of jumping. */
	function alignTo(
		scroller: HTMLElement,
		anchors: readonly SourceAnchor[],
		viewportCenter: number
	): void {
		const scrollerRect = scroller.getBoundingClientRect();
		const alignments = anchors.flatMap((anchor) => {
			const entry = scroller.querySelector<HTMLElement>(
				`[data-annotation-rail-entry="${CSS.escape(anchor.id)}"]`
			);
			if (!entry) return [];
			const entryRect = entry.getBoundingClientRect();
			const entryCenter =
				entryRect.top - scrollerRect.top + scroller.scrollTop + entryRect.height / 2;
			const targetY = Math.min(scrollerRect.bottom, Math.max(scrollerRect.top, anchor.viewportY));
			return [{ source: anchor.viewportY, target: entryCenter - (targetY - scrollerRect.top) }];
		});
		const target = interpolatedScrollTarget(alignments, viewportCenter);
		if (target !== null) scroller.scrollTop = target;
	}

	/**
	 * Follows the region the annotated source scrolls in. Listening to that element rather than to
	 * every scroll on the page keeps unrelated scrollers, such as a code block's own horizontal
	 * scrollbar or a dropdown, from paying for an alignment pass.
	 */
	function followSourceScroll(node: HTMLElement) {
		const unregister = navigation.registerRailAligner((anchors, viewportCenter) =>
			alignTo(node, anchors, viewportCenter)
		);
		let frame = 0;
		const schedule = () => {
			cancelAnimationFrame(frame);
			frame = requestAnimationFrame(() => navigation.alignRail());
		};
		const source = navigation.sourceScroller;
		source?.addEventListener('scroll', schedule, { passive: true });
		window.addEventListener('resize', schedule);
		schedule();
		return () => {
			cancelAnimationFrame(frame);
			source?.removeEventListener('scroll', schedule);
			window.removeEventListener('resize', schedule);
			unregister();
		};
	}

	function onEntryKeydown(event: KeyboardEvent, entry: T) {
		if (!event.defaultPrevented && !event.altKey && !event.ctrlKey && !event.metaKey) {
			const direction = event.key === 'ArrowUp' ? 'up' : event.key === 'ArrowDown' ? 'down' : null;
			if (direction && caretAtBoundary(event.target, direction)) {
				const index = entries.findIndex((candidate) => candidate.id === entry.id);
				const next = entries[index + (direction === 'down' ? 1 : -1)];
				if (next) {
					event.preventDefault();
					focusEntry(
						next,
						direction === 'down' ? 'start' : 'end',
						event.currentTarget as HTMLElement
					);
				}
				return;
			}
		}
		if (entry.focus || (event.key !== 'Enter' && event.key !== ' ')) return;
		event.preventDefault();
		void revealSource(entry);
	}
</script>

<aside
	aria-label={label}
	{@attach followSourceScroll}
	class={cn(
		'h-full overflow-y-auto overscroll-contain overscroll-y-contain',
		compact ? 'p-2' : 'p-4',
		className
	)}
>
	{#if showLabel}
		<h2 class="mb-4 text-lg font-semibold text-surface-950-50">{label}</h2>
	{/if}
	{#if entries.length === 0}
		{#if empty}<p class="text-sm text-surface-600-400">{empty}</p>{/if}
	{:else}
		<ol class="space-y-3">
			{#each entries as entry (entry.id)}
				<li
					data-annotation-rail-entry={entry.id}
					class={cn(
						'scroll-m-2',
						navigation.selectedId === entry.id && '[&_[data-annotation-id]]:border-primary-400',
						navigation.selectedId !== entry.id &&
							navigation.hoveredId === entry.id &&
							'[&_[data-annotation-id]]:border-primary-400/60'
					)}
					{@attach (node) => entryAttachment(node, entry)}
					onkeydowncapture={(event) => onEntryKeydown(event, entry)}
					onpointerdown={() => void revealSource(entry)}
					onfocusin={() => void revealSource(entry)}
					onmouseenter={() => navigation.hover(entry.id)}
					onmouseleave={() => navigation.hover(null)}
				>
					{#if entry.sourceContext}
						<p class="mb-1 px-1 text-xs text-surface-600-400">{entry.sourceContext}</p>
					{/if}
					{#if entry.focus}
						{@render content(entry)}
					{:else}
						<button
							type="button"
							class="sr-only rounded-md focus:not-sr-only focus:mb-2 focus:block focus:px-2 focus:py-1 focus:outline-none focus-visible:ring-2 focus-visible:ring-focus-ring"
						>
							{entry.sourceContext ?? label}
						</button>
						{@render content(entry)}
					{/if}
				</li>
			{/each}
		</ol>
	{/if}
</aside>
