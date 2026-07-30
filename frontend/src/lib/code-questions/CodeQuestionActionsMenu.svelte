<script lang="ts">
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';
	import LinkIcon from '@lucide/svelte/icons/link';
	import MoreHorizontalIcon from '@lucide/svelte/icons/more-horizontal';
	import TrashIcon from '@lucide/svelte/icons/trash-2';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import { m } from '$lib/paraglide/messages';

	let {
		aplusHref = '',
		oncopy,
		ondelete
	}: {
		aplusHref?: string;
		oncopy: () => void;
		ondelete: (trigger: HTMLButtonElement) => void;
	} = $props();

	let triggerElement = $state<HTMLButtonElement | null>(null);
</script>

<AppMenu
	bind:triggerElement
	triggerAriaLabel={m.common_actions()}
	triggerTitle={m.common_actions()}
	triggerClass="btn-icon btn-icon-sm preset-tonal touch-target"
	positioning={{ placement: 'bottom-end' }}
	contentClass="min-w-44"
>
	{#snippet trigger()}
		<MoreHorizontalIcon class="size-4" aria-hidden="true" />
	{/snippet}
	<AppMenuItem onclick={oncopy} class="flex items-center gap-2">
		<LinkIcon class="size-4" aria-hidden="true" />
		{m.code_questions_copy()}
	</AppMenuItem>
	{#if aplusHref}
		<AppMenuItem
			href={aplusHref}
			target="_blank"
			rel="noopener noreferrer"
			class="flex items-center gap-2"
		>
			<ExternalLinkIcon class="size-4" aria-hidden="true" />
			{m.code_questions_aplus_profile()}
		</AppMenuItem>
	{/if}
	<AppMenuItem
		danger
		onclick={() => {
			if (triggerElement) ondelete(triggerElement);
		}}
		class="flex items-center gap-2"
	>
		<TrashIcon class="size-4" aria-hidden="true" />
		{m.common_delete()}
	</AppMenuItem>
</AppMenu>
