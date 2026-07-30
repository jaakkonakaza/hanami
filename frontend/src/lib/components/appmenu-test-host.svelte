<script lang="ts">
	import AppMenu from './AppMenu.svelte';
	import AppMenuItem from './AppMenuItem.svelte';

	// Browser-test host: AppMenu needs trigger/children snippets, which cannot
	// be built from plain props in the test file.
	let {
		menu = true,
		closeOnSelect = true,
		disabledSecond = false,
		disabledLink = false,
		onpick = () => {}
	}: {
		menu?: boolean;
		closeOnSelect?: boolean;
		disabledSecond?: boolean;
		disabledLink?: boolean;
		onpick?: (value: string) => void;
	} = $props();

	let open = $state(false);
</script>

<button type="button">Outside</button>
<AppMenu bind:open {menu} {closeOnSelect} triggerClass="rounded border px-2 py-1">
	{#snippet trigger()}Open menu{/snippet}
	{#if menu}
		<AppMenuItem onclick={() => onpick('first')}>First action</AppMenuItem>
		<AppMenuItem danger disabled={disabledSecond} onclick={() => onpick('second')}
			>Second action</AppMenuItem
		>
		<AppMenuItem href="#somewhere" disabled={disabledLink} onclick={() => onpick('link')}
			>Link action</AppMenuItem
		>
	{:else}
		<button type="button" onclick={() => onpick('custom')}>Custom content</button>
	{/if}
</AppMenu>
<p data-testid="open-state">{open ? 'open' : 'closed'}</p>
