<script lang="ts">
	import CodeXmlIcon from '@lucide/svelte/icons/code-xml';
	import XIcon from '@lucide/svelte/icons/x';
	import { cn, navbarIconButton } from '$lib/utils/tailwind';

	let {
		open,
		label,
		closeLabel,
		onclick,
		id,
		appearance = 'tonal',
		class: className
	}: {
		open: boolean;
		label: string;
		closeLabel: string;
		onclick: (event: MouseEvent) => void;
		id?: string;
		appearance?: 'tonal' | 'navbar';
		class?: string;
	} = $props();
</script>

<button
	{id}
	type="button"
	class={cn(
		appearance === 'navbar' ? navbarIconButton : 'touch-target btn-icon preset-tonal btn-icon-sm',
		className
	)}
	aria-label={open ? closeLabel : label}
	title={open ? closeLabel : label}
	aria-expanded={open}
	{onclick}
>
	{#if open}
		<XIcon class="size-4" aria-hidden="true" />
	{:else}
		<CodeXmlIcon class="size-4" aria-hidden="true" />
	{/if}
</button>
