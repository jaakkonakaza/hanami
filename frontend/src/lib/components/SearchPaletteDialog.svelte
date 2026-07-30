<script lang="ts" generics="Item">
	import Loader from '@lucide/svelte/icons/loader';
	import Search from '@lucide/svelte/icons/search';
	import type { Snippet } from 'svelte';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { ListNavigation } from '$lib/utils/list-navigation.svelte';
	import { cn } from '$lib/utils/tailwind';

	type RowContext = {
		activeIndex: number;
		optionAttrs: (index: number) => {
			id: string;
			role: 'option';
			'aria-selected': boolean;
			tabindex: -1;
		};
		setActive: (index: number) => void;
	};

	let {
		title,
		placeholder,
		query = $bindable(),
		items,
		key,
		optionIdPrefix,
		maxQueryLength,
		loading = false,
		onSelect,
		oninput,
		onclose,
		returnFocus,
		panelClass,
		persistentHeader,
		header,
		row,
		emptyState,
		footer,
		content
	}: {
		title: string;
		placeholder: string;
		query: string;
		items: Item[];
		key: (item: Item) => string | number;
		optionIdPrefix: string;
		maxQueryLength?: number;
		loading?: boolean;
		onSelect: (index: number) => void;
		oninput?: () => void;
		onclose: () => void;
		returnFocus?: HTMLElement | null;
		/** Extra panel geometry, merged after the default height cap. */
		panelClass?: string;
		/** Header rendered above both searchable and custom content. */
		persistentHeader?: Snippet;
		header?: Snippet;
		row: Snippet<[Item, number, RowContext]>;
		emptyState: Snippet;
		footer?: Snippet;
		content?: Snippet;
	} = $props();

	const optionId = (index: number) => `${optionIdPrefix}-${index}`;
	const listboxId = $derived(`${optionIdPrefix}-listbox`);
	let searchFocused = false;

	function focusSearchOnce(node: HTMLInputElement) {
		if (!searchFocused) {
			searchFocused = true;
			node.focus();
		}
	}

	const nav = new ListNavigation({
		count: () => items.length,
		optionId,
		onSelect: (index) => onSelect(index)
	});

	export function reset(index = 0) {
		nav.reset(index);
	}

	const rowContext: RowContext = {
		get activeIndex() {
			return nav.activeIndex;
		},
		optionAttrs: (index: number) => ({
			id: optionId(index),
			role: 'option',
			'aria-selected': index === nav.activeIndex,
			tabindex: -1
		}),
		setActive: (index: number) => nav.setActive(index)
	};
</script>

<AppDialog
	{title}
	titleHidden
	align="top"
	{onclose}
	{returnFocus}
	panelClass={cn('max-h-[60vh]', panelClass)}
	bodyClass="flex min-h-0 flex-col overflow-hidden p-0"
>
	{@render persistentHeader?.()}
	{#if !content}
		<div class="relative border-b border-surface-300-700 p-3">
			{#if loading}
				<Loader
					class="absolute top-1/2 left-6 size-4 -translate-y-1/2 animate-spin text-surface-700"
				/>
			{:else}
				<Search class="absolute top-1/2 left-6 size-4 -translate-y-1/2 text-surface-700" />
			{/if}
			<input
				type="text"
				maxlength={maxQueryLength}
				role="combobox"
				bind:value={query}
				onkeydown={nav.onkeydown}
				{oninput}
				{placeholder}
				aria-label={placeholder}
				aria-autocomplete="list"
				aria-controls={listboxId}
				aria-expanded="true"
				aria-activedescendant={nav.activeId}
				aria-busy={loading}
				class="input bg-surface-50-950 py-2 pr-3 pl-9"
				{@attach focusSearchOnce}
			/>
		</div>
	{/if}
	{@render header?.()}
	{#if content}
		{@render content()}
	{:else}
		<div class="overflow-y-auto">
			<ul id={listboxId} role="listbox" class="flex flex-col gap-1 p-2">
				{#each items as item, index (key(item))}
					<li role="presentation">
						{@render row(item, index, rowContext)}
					</li>
				{/each}
			</ul>
			{#if items.length === 0}
				{@render emptyState()}
			{/if}
			{@render footer?.()}
		</div>
	{/if}
</AppDialog>
