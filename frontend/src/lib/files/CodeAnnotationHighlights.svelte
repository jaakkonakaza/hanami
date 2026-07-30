<script lang="ts" module>
	/** Fillet side in pixels, matching the corner radius the pieces round by. */
	const FILLET = 5;
</script>

<script lang="ts">
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';
	import { nearestScroller } from '$lib/utils/scroll';
	import type { AnnotationRenderData } from './codeblock-annotation-geometry';
	import type { CodeLineRect } from './codeblock-layout';
	import { getOptionalAnnotationNavigation } from '$lib/annotations/annotation-navigation.svelte';
	import { getScrollRegion } from '$lib/workspace/scroll-region.svelte';
	import { SvelteMap } from 'svelte/reactivity';
	import {
		cornerStyles,
		estimateAnnotationSpans,
		measureAnnotationSpans,
		type AnnotationPiece
	} from './codeblock-annotation-rects';

	type Props = {
		annotations: AnnotationRenderData[];
		lineRects: Array<CodeLineRect | undefined>;
		/** Character counts per line, used only to place highlights in the server render. */
		lineLengths: Array<number | undefined>;
		hoveredAnnotationId: string | null;
		selectedAnnotationId: string | null;
		highlightedAnnotationId: string | null;
		onActivate: (id: string) => void;
		onHover: (id: string | null) => void;
	};

	let {
		annotations,
		lineRects,
		lineLengths,
		hoveredAnnotationId,
		selectedAnnotationId,
		highlightedAnnotationId,
		onActivate,
		onHover
	}: Props = $props();

	const navigation = getOptionalAnnotationNavigation();
	const sourceRegion = getScrollRegion();

	/** Tells the rail which scroller the annotated code lives in. */
	$effect(() => {
		if (navigation && sourceRegion?.node) navigation.sourceScroller = sourceRegion.node;
	});

	let overlay = $state<HTMLElement | null>(null);
	const measured = new SvelteMap<string, AnnotationPiece[]>();

	function overlayAttachment(node: HTMLElement) {
		overlay = node;
		return () => {
			if (overlay === node) overlay = null;
		};
	}

	const region = (annotation: AnnotationRenderData) => ({
		id: annotation.id,
		startLine: annotation.startLine,
		startColumn: annotation.startColumn,
		endLine: annotation.endLine,
		endColumn: annotation.endColumn
	});

	/** Character width sets the tolerance below which two edges count as aligned. */
	function epsilonFor(wrapper: HTMLElement): number {
		const line = wrapper.querySelector<HTMLElement>('.code-content');
		const text = line?.textContent ?? '';
		if (!line || text.length === 0) return 2;
		return Math.max(1, line.getBoundingClientRect().width / text.length / 4);
	}

	/**
	 * Measures after paint, so the rects reflect settled layout. Reads are batched with no
	 * interleaved writes, and the wrapper rect is taken once for the whole pass.
	 */
	function measure(wrapper: HTMLElement): Array<[string, AnnotationPiece[]]> {
		const wrapperRect = wrapper.getBoundingClientRect();
		const origin = { left: wrapperRect.left - wrapper.scrollLeft };
		const lineContents: Array<HTMLElement | undefined> = [];
		for (const element of wrapper.querySelectorAll<HTMLElement>('.code-line')) {
			const line = Number(element.dataset.line);
			const content = element.querySelector<HTMLElement>('.code-content');
			if (Number.isFinite(line) && content) lineContents[line - 1] = content;
		}
		const epsilon = epsilonFor(wrapper);
		return annotations.flatMap((annotation) => {
			const spans = measureAnnotationSpans(origin, lineContents, lineRects, region(annotation));
			return spans.length === 0
				? []
				: [[annotation.id, cornerStyles(spans, epsilon)] as [string, AnnotationPiece[]]];
		});
	}

	$effect(() => {
		void annotations;
		void lineRects;
		const wrapper = overlay?.parentElement;
		if (!wrapper) return;
		const frame = requestAnimationFrame(() => {
			const next = measure(wrapper);
			const fresh = new Set(next.map(([id]) => id));
			for (const id of measured.keys()) if (!fresh.has(id)) measured.delete(id);
			for (const [id, pieces] of next) measured.set(id, pieces);
		});
		return () => cancelAnimationFrame(frame);
	});

	/**
	 * Measured pieces win once a frame has painted; until then, and for an annotation added since the
	 * last pass, columns are estimated so highlights never pop in. Keying by annotation means a
	 * removed annotation disappears immediately rather than lingering for a frame.
	 */
	const groups = $derived(
		annotations.flatMap((annotation) => {
			const pieces =
				measured.get(annotation.id) ??
				(() => {
					const spans = estimateAnnotationSpans(lineRects, lineLengths, region(annotation));
					return spans.length === 0 ? null : cornerStyles(spans, 2);
				})();
			return pieces ? [{ annotation, pieces }] : [];
		})
	);

	const cornerRadii = (piece: AnnotationPiece) =>
		[
			['top-left', piece.start.top],
			['bottom-left', piece.start.bottom],
			['top-right', piece.end.top],
			['bottom-right', piece.end.bottom]
		]
			.map(
				([corner, style]) => `border-${corner}-radius:${style === 'extern' ? 'var(--radius)' : '0'}`
			)
			.join(';');

	const pieceStyle = (piece: AnnotationPiece, x: number, y: number) =>
		`left:${x}px; top:${y}px; width:${piece.right - piece.left}px; height:${piece.height}px; ${cornerRadii(piece)};`;

	/** Concave corners, each drawn just outside the edge it softens. */
	const filletsFor = (piece: AnnotationPiece, x: number, y: number) =>
		[
			{ side: 'tl', on: piece.start.top === 'intern', x: x - FILLET, y },
			{
				side: 'bl',
				on: piece.start.bottom === 'intern',
				x: x - FILLET,
				y: y + piece.height - FILLET
			},
			{ side: 'tr', on: piece.end.top === 'intern', x: x + (piece.right - piece.left), y },
			{
				side: 'br',
				on: piece.end.bottom === 'intern',
				x: x + (piece.right - piece.left),
				y: y + piece.height - FILLET
			}
		].filter((fillet) => fillet.on);

	/** Publishes hover so the matching comment lights up, as well as the code. */
	function hoverAnnotation(id: string | null) {
		onHover(id);
		navigation?.hover(id);
	}

	function revealInSourceRegion(node: HTMLElement): void {
		const source = sourceRegion?.node ?? nearestScroller(node);
		if (!source) return;
		const sourceRect = source.getBoundingClientRect();
		const nodeRect = node.getBoundingClientRect();
		source.scrollTop += nodeRect.top - sourceRect.top - (source.clientHeight - nodeRect.height) / 2;
	}

	function sourceAttachment(node: HTMLElement, id: string) {
		return navigation?.registerSource(id, {
			reveal: () => revealInSourceRegion(node),
			focus: () => {
				node.querySelector<HTMLButtonElement>('.hitarea')?.focus({ preventScroll: true });
				const codeWrapper = node.closest<HTMLElement>('.code-wrapper');
				if (codeWrapper) codeWrapper.scrollLeft = 0;
			},
			viewportY: () => {
				const rect = node.getBoundingClientRect();
				return rect.height > 0 ? (rect.top + rect.bottom) / 2 : null;
			}
		});
	}
</script>

<div
	{@attach overlayAttachment}
	class="annotation-overlay pointer-events-none absolute inset-0 select-none"
>
	{#each groups as { annotation, pieces } (annotation.id)}
		{@const bounds = {
			top: Math.min(...pieces.map((piece) => piece.top)),
			bottom: Math.max(...pieces.map((piece) => piece.top + piece.height)),
			left: Math.min(...pieces.map((piece) => piece.left)),
			right: Math.max(...pieces.map((piece) => piece.right))
		}}
		<div
			id={`a-${annotation.id}`}
			{@attach (node) => sourceAttachment(node, annotation.id)}
			data-tone={annotation.tone}
			class={cn(
				'annotation-group',
				hoveredAnnotationId === annotation.id ||
					highlightedAnnotationId === annotation.id ||
					navigation?.hoveredId === annotation.id ||
					navigation?.selectedId === annotation.id
					? 'hover'
					: '',
				selectedAnnotationId === annotation.id ? 'selected' : ''
			)}
			style={`left:${bounds.left}px; top:${bounds.top}px; width:${bounds.right - bounds.left}px; height:${bounds.bottom - bounds.top}px;`}
		>
			{#each pieces as piece, index (index)}
				{@const x = piece.left - bounds.left}
				{@const y = piece.top - bounds.top}
				{#if index === 0}
					<button
						type="button"
						class="hitarea"
						aria-label={`${m.code_open_annotation()}: ${annotation.startLine}${annotation.endLine === annotation.startLine ? '' : `\u2013${annotation.endLine}`}`}
						style={pieceStyle(piece, x, y)}
						onclick={() => onActivate(annotation.id)}
						onmouseenter={() => hoverAnnotation(annotation.id)}
						onmouseleave={() => hoverAnnotation(null)}
					></button>
				{:else}
					<!-- Later pieces extend the first piece's pointer target without adding keyboard stops. -->
					<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
					<span
						class="hitarea"
						style={pieceStyle(piece, x, y)}
						onclick={() => onActivate(annotation.id)}
						onmouseenter={() => hoverAnnotation(annotation.id)}
						onmouseleave={() => hoverAnnotation(null)}
					></span>
				{/if}
				{#each filletsFor(piece, x, y) as fillet (fillet.side)}
					<span
						class={`fillet fillet-${fillet.side}`}
						style={`left:${fillet.x}px; top:${fillet.y}px;`}
					></span>
				{/each}
			{/each}
		</div>
	{/each}
</div>

<style>
	.annotation-overlay {
		/* The overlay never contributes layout, so it can never make the code wrapper scroll. */
		z-index: 2;
		contain: size style;
	}

	.annotation-group {
		position: absolute;
		display: block;
	}

	.hitarea {
		position: absolute;
		display: block;
		pointer-events: auto;
		border: none;
		padding: 0;
		--radius: 0.3rem;
		background-color: var(--color);
	}

	.fillet {
		position: absolute;
		width: 5px;
		height: 5px;
		pointer-events: none;
	}

	/* Each fillet fills the notch outside a concave corner, leaving a rounded quarter cut out. */
	.fillet-tl {
		background: radial-gradient(circle at 0% 100%, transparent 4.9px, var(--color) 5px);
	}

	.fillet-bl {
		background: radial-gradient(circle at 0% 0%, transparent 4.9px, var(--color) 5px);
	}

	.fillet-tr {
		background: radial-gradient(circle at 100% 100%, transparent 4.9px, var(--color) 5px);
	}

	.fillet-br {
		background: radial-gradient(circle at 100% 0%, transparent 4.9px, var(--color) 5px);
	}

	/* The same ramps the comment card and the tone dot use, so a highlight matches its comment. */
	.annotation-group {
		--annotation-tone: var(--color-warning-500);
		--annotation-alpha: 28%;
		--color: color-mix(in srgb, var(--annotation-tone) var(--annotation-alpha), transparent);
	}

	.annotation-group[data-tone='good'] {
		--annotation-tone: var(--color-success-500);
	}

	.annotation-group[data-tone='info'] {
		--annotation-tone: var(--color-tertiary-500);
	}

	.annotation-group[data-tone='improve'] {
		--annotation-tone: var(--color-error-500);
	}

	.annotation-group.selected {
		--annotation-alpha: 58%;
	}

	.annotation-group.hover {
		--annotation-alpha: 46%;
	}

	.annotation-group.hover .hitarea {
		cursor: pointer;
	}
</style>
