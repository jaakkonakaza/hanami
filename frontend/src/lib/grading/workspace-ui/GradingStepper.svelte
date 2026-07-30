<script lang="ts">
	import CheckIcon from '@lucide/svelte/icons/check';
	import ChevronLeftIcon from '@lucide/svelte/icons/chevron-left';
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import { tick } from 'svelte';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import { localized } from '$lib/grading/rubric';
	import type { GradingStep } from './steps';
	import { scrollBehavior } from '$lib/utils/scroll';

	let {
		steps,
		active,
		done,
		lang,
		onStep
	}: {
		steps: GradingStep[];
		active: number;
		done: boolean[];
		lang: string;
		onStep: (index: number) => void;
	} = $props();

	const stepLabel = (step: GradingStep): string =>
		step.kind === 'category' ? localized(step.category.title, lang) : m.pages_finalize();

	let stepList: HTMLDivElement;

	$effect(() => {
		void active;
		void tick().then(() => {
			stepList
				?.querySelector<HTMLElement>('[aria-current="step"]')
				?.scrollIntoView({ block: 'nearest', inline: 'center', behavior: scrollBehavior() });
		});
	});
</script>

<div class="shrink-0 border-b border-surface-300-700 bg-surface-50-950 px-4 py-2 md:px-6">
	<nav aria-label={m.pages_steps_nav()} class="flex items-center gap-1">
		<button
			type="button"
			onclick={() => onStep(active - 1)}
			disabled={active === 0}
			aria-label={m.pages_prev_step()}
			title={m.pages_prev_step()}
			class="touch-target shrink-0 rounded p-1 text-surface-700-300 hover:preset-tonal disabled:opacity-40"
		>
			<ChevronLeftIcon class="size-4" aria-hidden="true" />
		</button>
		<div
			bind:this={stepList}
			class="flex min-w-0 grow [scrollbar-width:none] items-center gap-1 overflow-x-auto overflow-y-hidden [&::-webkit-scrollbar]:hidden"
		>
			{#each steps as step (step.index)}
				{@const isActive = step.index === active}
				{@const isDone = done[step.index]}
				<button
					type="button"
					onclick={() => onStep(step.index)}
					aria-current={isActive ? 'step' : undefined}
					class={cn(
						'flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-medium whitespace-nowrap transition-colors',
						isActive
							? 'border-primary-500 bg-primary-100 text-primary-950 dark:bg-primary-950 dark:text-primary-100'
							: 'border-surface-300-700 text-surface-700-300 hover:bg-surface-100 dark:hover:bg-surface-800'
					)}
				>
					<span
						class={cn(
							'flex size-4 items-center justify-center rounded-full text-[10px]',
							isDone
								? 'bg-success-200 text-success-950 dark:bg-success-950 dark:text-success-100'
								: isActive
									? 'bg-primary-500 text-primary-contrast-500'
									: 'bg-surface-200-800 text-surface-700-300'
						)}
					>
						{#if isDone}
							<CheckIcon class="size-3" aria-hidden="true" />
							<span class="sr-only">{m.pages_step_done()}</span>
						{:else}
							{step.index + 1}
						{/if}
					</span>
					{stepLabel(step)}
				</button>
			{/each}
		</div>
		<button
			type="button"
			onclick={() => onStep(active + 1)}
			disabled={active >= steps.length - 1}
			aria-label={m.pages_next_step()}
			title={m.pages_next_step()}
			class="touch-target shrink-0 rounded p-1 text-surface-700-300 hover:preset-tonal disabled:opacity-40"
		>
			<ChevronRightIcon class="size-4" aria-hidden="true" />
		</button>
	</nav>
</div>
