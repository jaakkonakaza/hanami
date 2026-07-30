<script lang="ts">
	import './codeblock-layout.css';
	import { m } from '$lib/paraglide/messages';
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import { collapsedTemplateLayout, type CodeLine } from './codeblock-model';
	import type { CodeLineRect } from './codeblock-layout';
	import type { TemplateRangeView } from './codeblock-model';
	import type { AnnotationRenderData } from './codeblock-annotation-geometry';
	import CodeAnnotationHighlights from './CodeAnnotationHighlights.svelte';
	import { onDestroy, onMount, tick, untrack } from 'svelte';

	type Props = {
		paletteCss: string;
		lines: CodeLine[];
		templateRanges: TemplateRangeView[];
		lineRects: Array<CodeLineRect | undefined>;
		annotations: AnnotationRenderData[];
		spacerHeights: Record<number, number>;
		editable: boolean;
		hoveredAnnotationId: string | null;
		selectedAnnotationId: string | null;
		highlightedAnnotationId: string | null;
		wrapperElement: HTMLElement;
		widthSensorElement: HTMLElement;
		codeElement: HTMLElement;
		registerLine: (node: HTMLElement, index: number) => { destroy: () => void };
		onKeydown: (event: KeyboardEvent) => void;
		onMousedown: () => void;
		onKeyup: (event: KeyboardEvent) => void;
		onActivateAnnotation: (id: string) => void;
		onHoverAnnotation: (id: string | null) => void;
		onToggleTemplateRange: (key: string) => void;
		renderBatchSize?: number;
		onRenderProgress?: (renderedLineCount: number, totalLineCount: number) => void;
	};

	let {
		paletteCss,
		lines,
		templateRanges,
		lineRects,
		annotations,
		spacerHeights,
		editable,
		hoveredAnnotationId,
		selectedAnnotationId,
		highlightedAnnotationId,
		wrapperElement = $bindable(),
		widthSensorElement = $bindable(),
		codeElement = $bindable(),
		registerLine,
		onKeydown,
		onMousedown,
		onKeyup,
		onActivateAnnotation,
		onHoverAnnotation,
		onToggleTemplateRange,
		renderBatchSize,
		onRenderProgress
	}: Props = $props();
	const styleElement = 'style';
	const newline = '\n';
	const hiddenLineIndexes = $derived(collapsedTemplateLayout(templateRanges).hiddenLineIndexes);
	const collapsedRangesByStart = $derived(
		new Map(
			templateRanges
				.filter((range) => range.collapsed)
				.map((range) => [range.firstContentIdx, range])
		)
	);
	const hasLineRects = $derived(lineRects.some(Boolean));
	let renderedLineCount = $state(
		untrack(() => (renderBatchSize === undefined || renderBatchSize <= 0 ? lines.length : 0))
	);
	const reservedHeight = $derived.by(() => {
		if (renderedLineCount >= lines.length) return null;
		const lastLineRect = lineRects.findLast((rect) => rect !== undefined);
		return lastLineRect ? `calc(${lastLineRect.bottom}px + 1rem)` : null;
	});
	let renderFrame: number | undefined;
	let renderPass = 0;
	let canScrollLeft = $state(false);
	let canScrollRight = $state(false);

	function updateScrollShadows() {
		if (!wrapperElement) return;
		const maximum = wrapperElement.scrollWidth - wrapperElement.clientWidth;
		canScrollLeft = wrapperElement.scrollLeft > 0;
		canScrollRight = wrapperElement.scrollLeft < maximum;
	}

	function renderNextBatch() {
		renderFrame = undefined;
		const totalLineCount = lines.length;
		const batchSize = renderBatchSize;
		if (batchSize === undefined || batchSize <= 0) {
			renderedLineCount = totalLineCount;
		} else if (renderedLineCount < totalLineCount) {
			renderedLineCount = Math.min(totalLineCount, renderedLineCount + batchSize);
		}
		if (renderedLineCount < totalLineCount) {
			onRenderProgress?.(renderedLineCount, totalLineCount);
			renderFrame = requestAnimationFrame(renderNextBatch);
			return;
		}
		// The completion report drives layout measurement, so it must not fire until the final
		// batch has flushed to the DOM.
		const pass = renderPass;
		void tick().then(() => {
			if (pass === renderPass) onRenderProgress?.(totalLineCount, totalLineCount);
		});
	}

	$effect(() => {
		void lines;
		void renderBatchSize;
		untrack(() => {
			if (renderFrame !== undefined) cancelAnimationFrame(renderFrame);
			renderFrame = undefined;
			renderPass += 1;
			renderedLineCount = 0;
			renderNextBatch();
		});
	});

	$effect(() => {
		void renderedLineCount;
		void tick().then(updateScrollShadows);
	});

	onMount(() => {
		const observer = new ResizeObserver(updateScrollShadows);
		observer.observe(wrapperElement);
		updateScrollShadows();
		return () => observer.disconnect();
	});

	onDestroy(() => {
		renderPass += 1;
		if (renderFrame !== undefined) cancelAnimationFrame(renderFrame);
	});
</script>

<svelte:element this={styleElement}>{paletteCss}</svelte:element>
<div class="codeblock-layer pointer-events-none absolute top-0 right-0 bottom-0 left-10 z-30 mx-3">
	{#if hasLineRects}
		{#each templateRanges as range (range.startIdx)}
			{@const startRect =
				lineRects[range.collapsed ? range.firstContentIdx : range.startIdx] ??
				lineRects[range.firstContentIdx]}
			{@const endRect = lineRects[range.collapsed ? range.lastContentIdx : range.endIdx]}
			{#if startRect && endRect}
				{@const singleLineGapHeight =
					range.collapsed && range.firstContentIdx === range.lastContentIdx ? startRect.height : 0}
				<div
					class="template-block absolute w-full rounded-md"
					style={`top:${startRect.top}px; height:${endRect.bottom - startRect.top + singleLineGapHeight}px;`}
				></div>
			{/if}
			{#if startRect}
				{#if range.collapsible}<button
						type="button"
						tabindex={editable ? -1 : range.collapsed ? -1 : 0}
						data-label={m.code_template()}
						data-template-control="label"
						data-template-key={range.key}
						data-template-start-line={lines[range.startIdx].line}
						data-template-first-line={lines[range.firstContentIdx].line}
						class="template-label pointer-events-auto inline-flex items-center gap-0.5 rounded-md px-1.5 py-0.5 font-mono text-[0.6875rem] font-medium"
						style={`top:${startRect.top}px;`}
						aria-expanded={!range.collapsed}
						aria-label={range.collapsed ? m.code_expand_template() : m.code_collapse_template()}
						title={range.collapsed ? m.code_expand_template() : m.code_collapse_template()}
						onkeydown={onKeydown}
						onclick={() => onToggleTemplateRange(range.key)}
						><ChevronDownIcon
							class={`size-3 transition-transform ${range.collapsed ? '-rotate-90' : ''}`}
							aria-hidden="true"
						/></button
					>{:else}<span
						aria-hidden="true"
						data-label={m.code_template()}
						class="template-label inline-flex rounded-md px-1.5 py-0.5 font-mono text-[0.6875rem] font-medium"
						style={`top:${startRect.top}px;`}
					></span>{/if}
				{#if range.collapsed}<button
						type="button"
						tabindex={editable ? -1 : 0}
						data-label={m.code_hidden_template_lines({ count: range.hiddenLineCount })}
						data-template-control="gap"
						data-template-key={range.key}
						data-template-first-line={lines[range.firstContentIdx].line}
						data-template-last-line={lines[range.lastContentIdx].line}
						class="template-gap-control pointer-events-auto font-mono"
						style={`top:${startRect.bottom}px;`}
						aria-label={m.code_expand_template()}
						title={m.code_expand_template()}
						onkeydown={onKeydown}
						onclick={() => onToggleTemplateRange(range.key)}
						><span class="template-gap-label-area"
							><span class="template-gap-label"
								>{m.code_hidden_template_lines({ count: range.hiddenLineCount })}</span
							></span
						></button
					>{/if}
			{/if}
		{/each}
	{/if}
</div>
<!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
<div
	class="code-wrapper relative z-20 max-w-full overflow-x-auto overflow-y-hidden bg-transparent py-4 pr-4 text-sm"
	style:min-height={reservedHeight}
	bind:this={wrapperElement}
	tabindex={0}
	role="group"
	aria-label={m.editor_code_block()}
	onkeydowncapture={onKeydown}
	onmousedown={(event) => {
		if (!(event.target as Element).closest('button')) onMousedown();
	}}
	onkeyup={(event) => {
		if (!(event.target as Element).closest('button')) onKeyup(event);
	}}
	onscroll={updateScrollShadows}
>
	<div bind:this={widthSensorElement} class="absolute inset-x-0 top-0 h-0" aria-hidden="true"></div>
	<div class="code-scroll-content">
		<pre
			contenteditable={editable ? 'plaintext-only' : 'false'}
			spellcheck="false"
			onbeforeinput={(event) => event.preventDefault()}
			class="code-block group cursor-text bg-transparent font-mono"><code bind:this={codeElement}
				>{#each lines.slice(0, renderedLineCount) as line, index (line.line)}{@const collapsedRange =
						collapsedRangesByStart.get(index)}{#if !hiddenLineIndexes.has(index)}<span
							class="code-line"
							data-line={line.line}
							use:registerLine={index}
							><span class="code-content"
								>{#each line.tokens as token, tokenIndex (tokenIndex)}<span
										class={`token syntax-${token.style}`}>{token.text}</span
									>{:else}<span class="token"></span>{/each}</span
							></span
						>{newline}{#if spacerHeights[line.line]}<div
								contenteditable="false"
								style={`height:${spacerHeights[line.line]}px;`}></div>{/if}{#if collapsedRange}<span
								class="template-gap"
								contenteditable="false"></span>{newline}{/if}{/if}{/each}</code
			></pre>
		{#if canScrollLeft}
			<span class="code-scroll-shadow code-scroll-shadow-left" aria-hidden="true"></span>
		{/if}
		{#if canScrollRight}
			<span class="code-scroll-shadow code-scroll-shadow-right" aria-hidden="true"></span>
		{/if}
	</div>

	<CodeAnnotationHighlights
		{annotations}
		{lineRects}
		lineLengths={lines.map((line) => line.length)}
		{hoveredAnnotationId}
		{selectedAnnotationId}
		{highlightedAnnotationId}
		onActivate={onActivateAnnotation}
		onHover={onHoverAnnotation}
	/>
</div>
