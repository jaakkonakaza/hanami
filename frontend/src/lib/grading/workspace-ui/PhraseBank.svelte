<script lang="ts">
	import PlusIcon from '@lucide/svelte/icons/plus';
	import LanguageVariantControl from '$lib/grading/LanguageVariantControl.svelte';
	import PaneSectionLabel from '$lib/components/PaneSectionLabel.svelte';
	import ToneDot from '$lib/annotations/ToneDot.svelte';
	import type { RubricCategory, RubricPhrase, RubricType } from '$lib/grading/rubric-model';
	import { localized, type RubricLanguage } from '$lib/grading/rubric';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import { formatNumber } from '$lib/utils/number';
	import type { ApplyController, ApplyResult } from './apply-controller.svelte';
	import { phraseGroups } from './steps';

	let {
		category,
		rubricType,
		controller,
		lang,
		languages,
		readonly,
		onLanguageChange,
		onApplied
	}: {
		category: RubricCategory;
		rubricType: RubricType;
		controller: ApplyController;
		lang: RubricLanguage;
		languages: RubricLanguage[];
		readonly: boolean;
		onLanguageChange: (language: RubricLanguage) => void;
		onApplied: (result: ApplyResult) => void;
	} = $props();

	const applied = $derived(controller.appliedPhraseIds(category.id));

	const groups = $derived(phraseGroups(category, lang));
	const phrasePointsAffectScore = $derived(rubricType === 'points');

	const pendingPhraseId = $derived(controller.pending?.phrase.id ?? null);

	function apply(phrase: RubricPhrase, force = false) {
		const result = controller.applyPhrase(category, phrase, lang, { force });
		if (result) onApplied(result);
	}

	function confirmGeneral() {
		const result = controller.confirmPendingGeneral();
		if (result) onApplied(result);
	}
</script>

<div class="space-y-1 px-2 pb-3">
	<div class="flex min-h-10 items-center justify-between gap-2 px-2 pt-2">
		<PaneSectionLabel>{m.pages_phrases_title()}</PaneSectionLabel>
		{#if languages.length > 1}
			<LanguageVariantControl
				label={m.pages_rubric_language()}
				{languages}
				value={lang}
				density="compact"
				onchange={(language) => onLanguageChange(language as RubricLanguage)}
			/>
		{/if}
	</div>
	{#if category.phrases.length === 0}
		<p class="px-2 text-xs text-surface-500">{m.pages_phrases_empty()}</p>
	{/if}
	{#each groups as group (group.label ?? '')}
		{#if group.label}
			<p class="px-2 pt-1 text-xs font-medium text-surface-600-400">
				{group.label}
			</p>
		{/if}
		{#each group.phrases as phrase (phrase.id)}
			{@const isApplied = applied.has(phrase.id)}
			<div class="group/phrase relative">
				<button
					type="button"
					onmousedown={(e) => e.preventDefault()}
					onclick={() => apply(phrase)}
					disabled={readonly}
					aria-pressed={isApplied}
					class={cn(
						'flex w-full items-start gap-2 rounded-lg border px-2 py-1.5 text-left text-sm transition-colors',
						isApplied
							? 'border-primary-400 bg-primary-100 text-primary-950 dark:border-primary-700 dark:bg-primary-950 dark:text-primary-100'
							: 'border-transparent hover:bg-surface-100-900 dark:text-surface-300',
						isApplied && !readonly && 'pr-12',
						readonly && 'cursor-default opacity-60 hover:bg-transparent dark:hover:bg-transparent'
					)}
				>
					<ToneDot tone={phrase.tone ?? null} class="mt-1.5" />
					<span class="min-w-0 grow">
						{localized(phrase.text, lang)}
						{#if phrasePointsAffectScore && phrase.points != null}
							<span class="text-surface-500">
								({phrase.points > 0 ? '+' : ''}{formatNumber(phrase.points)})
							</span>
						{/if}
					</span>
				</button>
				{#if isApplied && !readonly}
					<button
						type="button"
						onmousedown={(e) => e.preventDefault()}
						onclick={() => apply(phrase, true)}
						title={m.pages_apply_again()}
						class="touch-target absolute top-1/2 right-0.5 hidden -translate-y-1/2 items-center justify-center rounded-md border border-primary-400 bg-primary-50 text-primary-800 group-focus-within/phrase:flex group-hover/phrase:flex focus-visible:outline-2 focus-visible:outline-focus-ring dark:border-primary-700 dark:bg-primary-950 dark:text-primary-200 pointer-coarse:flex"
					>
						<PlusIcon class="size-3.5" aria-hidden="true" />
						<span class="sr-only">{m.pages_apply_again()}</span>
					</button>
				{/if}
				{#if pendingPhraseId === phrase.id}
					<div
						class="mx-1 mt-1 space-y-1.5 rounded-lg border border-primary-400 bg-primary-50 p-2 text-xs text-primary-950 dark:border-primary-700 dark:bg-primary-950 dark:text-primary-100"
						role="status"
					>
						<p>{m.pages_pending_prompt()}</p>
						<div class="flex items-center gap-1.5">
							<button type="button" onclick={confirmGeneral} class={cn(btnPrimary, 'btn-xs')}>
								{m.pages_pending_general()}
							</button>
							<button
								type="button"
								onclick={() => controller.cancelPending()}
								class="btn preset-tonal btn-xs"
							>
								{m.common_cancel()}
							</button>
						</div>
					</div>
				{/if}
			</div>
		{/each}
	{/each}
</div>
