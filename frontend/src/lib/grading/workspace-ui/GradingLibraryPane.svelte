<script lang="ts">
	import { type DividerJunction, JUNCTION_RADIUS } from '$lib/components/divider-junction.svelte';
	import { createResizableDivider } from '$lib/components/resizable-divider.svelte';
	import { cn } from '$lib/utils/tailwind';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import type { RubricCategory, RubricType } from '$lib/grading/rubric-model';
	import type { RubricLanguage } from '$lib/grading/rubric';
	import { m } from '$lib/paraglide/messages';
	import type { ApplyController, ApplyResult } from './apply-controller.svelte';
	import PhraseBank from './PhraseBank.svelte';
	import SubmissionFileList from './SubmissionFileList.svelte';
	import { onDestroy, untrack } from 'svelte';
	import { cookieStore } from '$lib/utils/cookie-store';

	let {
		review,
		junction,
		controller,
		activeCategory,
		rubricType,
		lang,
		languages,
		readonly,
		initialFilesPercent = 35,
		onFileActivate,
		activeFileKey,
		onLanguageChange,
		onApplied
	}: {
		review: ReviewState;
		junction: DividerJunction;
		controller: ApplyController;
		/** null on the Finalize step; the phrase bank hides there. */
		activeCategory: RubricCategory | null;
		rubricType: RubricType;
		lang: RubricLanguage;
		languages: RubricLanguage[];
		readonly: boolean;
		/** Height share of the file tree above the divider, in percent. */
		initialFilesPercent?: number;
		onFileActivate: (key: string) => void;
		activeFileKey?: string;
		onLanguageChange: (language: RubricLanguage) => void;
		onApplied: (result: ApplyResult) => void;
	} = $props();

	const MIN = 10;
	const MAX = 85;
	const DEFAULT_PERCENT = 35;
	const clamp = (percent: number) => Math.min(MAX, Math.max(MIN, percent));

	let split = $state<HTMLElement | null>(null);
	let separator = $state<HTMLElement | null>(null);
	let filesPercent = $state(untrack(() => clamp(initialFilesPercent)));

	function setFromClientY(clientY: number) {
		const el = split;
		if (!el) return;
		const rect = el.getBoundingClientRect();
		filesPercent = clamp(((clientY - rect.top) / rect.height) * 100);
	}

	const persist = () => cookieStore.set('grading-library-percent', filesPercent.toString());

	function reset() {
		filesPercent = DEFAULT_PERCENT;
		persist();
	}

	// The row divider ends at the column divider. Dragging near their junction
	// from either grab zone moves both splits and highlights both bars.
	// Registration also lets the column divider find the junction's y.
	const colResizer = $derived(junction.columns);

	$effect(() => {
		const el = separator;
		if (!el) return;
		return junction.registerRows({
			setFromClientY,
			persist,
			reset,
			junctionY: () => {
				const rect = el.getBoundingClientRect();
				return rect.top + rect.height / 2;
			}
		});
	});

	const nearJunction = (event: { clientX: number }): boolean => {
		const el = separator;
		if (!el || colResizer === null) return false;
		return el.getBoundingClientRect().right - event.clientX <= JUNCTION_RADIUS;
	};

	const divider = createResizableDivider({
		junction: () => junction,
		setFromPointer: (event) => setFromClientY(event.clientY),
		nearJunction,
		partner: () =>
			colResizer && {
				setFromClient: colResizer.setFromClientX,
				persist: colResizer.persist,
				reset: colResizer.reset
			},
		partnerCoord: (event) => event.clientX,
		persist,
		reset,
		onKey: (event) => {
			const step = 2;
			let nextPercent: number;
			switch (event.key) {
				case 'ArrowUp':
					event.preventDefault();
					nextPercent = filesPercent - step;
					break;
				case 'ArrowDown':
					event.preventDefault();
					nextPercent = filesPercent + step;
					break;
				case 'Home':
					event.preventDefault();
					nextPercent = MIN;
					break;
				case 'End':
					event.preventDefault();
					nextPercent = MAX;
					break;
				default:
					return;
			}
			filesPercent = clamp(nextPercent);
			persist();
		}
	});
	onDestroy(divider.dispose);
</script>

<div class="flex min-h-0 grow flex-col">
	<div bind:this={split} class="flex min-h-0 grow flex-col">
		<div
			class={['min-h-0 overflow-y-auto', activeCategory === null && 'grow']}
			style:flex-basis={activeCategory !== null ? `${filesPercent}%` : undefined}
			style:flex-shrink="0"
		>
			<SubmissionFileList
				{review}
				activeCategoryId={activeCategory?.id ?? null}
				{onFileActivate}
				{activeFileKey}
			/>
		</div>
		{#if activeCategory}
			<!-- Focusable separator is the WAI-ARIA window-splitter pattern; the a11y
			     checker doesn't recognize it as interactive. -->
			<!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
			<div
				bind:this={separator}
				role="separator"
				aria-orientation="horizontal"
				aria-label={m.resizer_label()}
				aria-valuemin={MIN}
				aria-valuemax={MAX}
				aria-valuenow={Math.round(filesPercent)}
				tabindex="0"
				class={cn(
					'group relative z-10 -my-1 flex h-3 shrink-0 items-center justify-center focus:outline-none',
					divider.hot || divider.dualDragging ? 'cursor-move' : 'cursor-row-resize'
				)}
				onpointerdown={divider.startPointer}
				onpointermove={divider.movePointer}
				onpointerup={divider.endPointer}
				onpointercancel={divider.endPointer}
				onlostpointercapture={divider.losePointerCapture}
				onpointerleave={divider.leavePointer}
				ondblclick={divider.onDblclick}
				onkeydown={divider.onKey}
			>
				<div
					class={cn(
						'h-px w-full bg-surface-300-700 transition-[height,background-color] group-hover:h-0.5 group-hover:bg-surface-400-600 group-focus-visible:ring-2 group-focus-visible:ring-focus-ring group-focus-visible:outline-none',
						(divider.hot || divider.dualDragging) && 'h-0.5 bg-surface-400-600'
					)}
				></div>
			</div>
			<div class="min-h-0 grow overflow-y-auto">
				{#key activeCategory.id}
					<PhraseBank
						category={activeCategory}
						{rubricType}
						{controller}
						{lang}
						{languages}
						{readonly}
						{onLanguageChange}
						{onApplied}
					/>
				{/key}
			</div>
		{/if}
	</div>
</div>
