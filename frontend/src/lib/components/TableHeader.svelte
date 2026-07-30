<script lang="ts">
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import ChevronUpIcon from '@lucide/svelte/icons/chevron-up';
	import ChevronsUpDownIcon from '@lucide/svelte/icons/chevrons-up-down';
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	type SortDirection = 'asc' | 'desc';

	let {
		label,
		ariaLabel = label,
		icon,
		direction = null,
		active = direction !== null,
		onsort,
		onactive,
		align = 'left',
		labelVisibility = 'always',
		sticky = false,
		compact = false,
		disabled = false,
		class: className,
		contentClass,
		indicatorClass
	}: {
		label: string;
		ariaLabel?: string;
		icon?: Snippet<[string]>;
		direction?: SortDirection | null;
		active?: boolean;
		onsort?: () => void;
		onactive?: () => void;
		align?: 'left' | 'right';
		labelVisibility?: 'always' | 'desktop' | 'never';
		sticky?: boolean;
		compact?: boolean;
		disabled?: boolean;
		class?: string;
		contentClass?: string;
		indicatorClass?: string;
	} = $props();

	const sortable = $derived(onsort !== undefined);
	const labelClass = $derived(
		labelVisibility === 'never'
			? 'sr-only'
			: labelVisibility === 'desktop'
				? 'hidden lg:inline'
				: 'inline'
	);
	const headerClass = $derived(
		cn(
			'border-b border-surface-300-700 bg-surface-50-950 p-0! text-xs font-medium text-surface-900 dark:text-surface-400',
			sticky && 'sticky top-0 z-10',
			align === 'right' ? 'text-right' : 'text-left',
			className
		)
	);
	const innerClass = $derived(
		cn(
			'group flex w-full min-w-0 items-center gap-1 px-2.5',
			compact ? 'min-h-10 py-1.5' : 'min-h-11 py-2',
			align === 'right' && 'justify-end',
			contentClass
		)
	);

	function handleKeydown(event: KeyboardEvent) {
		if (!['ArrowRight', 'ArrowLeft', 'Home', 'End'].includes(event.key)) return;
		const row =
			event.currentTarget instanceof HTMLElement ? event.currentTarget.closest('tr') : null;
		const headers = row
			? [...row.querySelectorAll<HTMLButtonElement>('button[data-table-sort-header]')]
			: [];
		const currentIndex = headers.indexOf(event.currentTarget as HTMLButtonElement);
		if (currentIndex === -1 || headers.length === 0) return;

		event.preventDefault();
		if (event.key === 'Home') headers[0]?.focus();
		else if (event.key === 'End') headers.at(-1)?.focus();
		else if (event.key === 'ArrowRight') headers[(currentIndex + 1) % headers.length]?.focus();
		else headers[(currentIndex - 1 + headers.length) % headers.length]?.focus();
	}
</script>

<th
	aria-sort={sortable
		? direction === 'asc'
			? 'ascending'
			: direction === 'desc'
				? 'descending'
				: 'none'
		: undefined}
	class={headerClass}
>
	{#if sortable}
		<button
			type="button"
			{disabled}
			data-table-sort-header
			tabindex={active ? 0 : -1}
			onclick={onsort}
			onfocus={onactive}
			onkeydown={handleKeydown}
			aria-label={ariaLabel}
			class={cn(
				innerClass,
				'transition-colors hover:text-surface-950 focus-visible:ring-2 focus-visible:ring-focus-ring focus-visible:outline-none focus-visible:ring-inset dark:hover:text-surface-200'
			)}
		>
			{#if icon}
				{@render icon('size-3.5 shrink-0 text-surface-600-400')}
			{/if}
			<span
				class={cn(
					'min-w-0 leading-tight break-normal',
					labelClass,
					align === 'right' && 'text-right'
				)}
			>
				{label}
			</span>
			{#if direction === 'asc'}
				<ChevronUpIcon
					class={cn('size-3 shrink-0 text-primary-800 dark:text-primary-300', indicatorClass)}
					aria-hidden="true"
				/>
			{:else if direction === 'desc'}
				<ChevronDownIcon
					class={cn('size-3 shrink-0 text-primary-800 dark:text-primary-300', indicatorClass)}
					aria-hidden="true"
				/>
			{:else}
				<ChevronsUpDownIcon
					class={cn(
						'size-3 shrink-0 text-surface-400 opacity-0 transition-opacity group-hover:opacity-100 group-focus-visible:opacity-100',
						indicatorClass
					)}
					aria-hidden="true"
				/>
			{/if}
		</button>
	{:else}
		<div class={innerClass}>
			{#if icon}
				{@render icon('size-3.5 shrink-0 text-surface-600-400')}
			{/if}
			<span
				class={cn(
					'min-w-0 leading-tight break-normal',
					labelClass,
					align === 'right' && 'text-right'
				)}
			>
				{label}
			</span>
		</div>
	{/if}
</th>
