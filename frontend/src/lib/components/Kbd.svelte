<script lang="ts">
	import { cn } from '$lib/utils/tailwind';
	import { formatShortcut, type Shortcut } from '$lib/utils/keyboard-shortcuts';
	import { useShortcutPlatform } from '$lib/utils/shortcut-platform.svelte';

	let { shortcut, class: className }: { shortcut: Shortcut; class?: string } = $props();

	const isMac = useShortcutPlatform();
	const label = $derived(formatShortcut(shortcut, isMac()));
</script>

<kbd
	class={cn(
		'flex px-1 text-xs leading-none font-medium text-surface-700 dark:text-surface-200',
		className
	)}
	aria-hidden="true"
>
	{label}
</kbd>
