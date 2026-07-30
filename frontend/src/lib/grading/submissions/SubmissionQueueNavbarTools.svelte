<script lang="ts">
	import EllipsisVerticalIcon from '@lucide/svelte/icons/ellipsis-vertical';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import SendIcon from '@lucide/svelte/icons/send';
	import WandSparklesIcon from '@lucide/svelte/icons/wand-sparkles';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import { m } from '$lib/paraglide/messages';
	import { formatNumber } from '$lib/utils/number';
	import { navbarPrimaryButton, navbarSecondaryButton } from '$lib/utils/tailwind';

	let {
		readyCount,
		autoAssignDisabled = false,
		sendDisabled = false,
		sendingAll = false,
		onAutoAssign,
		onSendReady,
		readOnly = false
	}: {
		readyCount: number | null;
		autoAssignDisabled?: boolean;
		sendDisabled?: boolean;
		sendingAll?: boolean;
		onAutoAssign?: () => void;
		onSendReady?: () => void;
		/** Omits the mutating controls entirely: a permanently disabled button reads as "not yet"
		 *  when the truth is "not yours". */
		readOnly?: boolean;
	} = $props();

	const pending = $derived(readyCount === null);
	const ready = $derived(readyCount ?? 0);
	const autoDisabled = $derived(pending || autoAssignDisabled || onAutoAssign === undefined);
	const readyDisabled = $derived(
		pending || sendDisabled || sendingAll || readyCount === 0 || onSendReady === undefined
	);
	const sendLabel = $derived(
		pending ? m.grading_queue_send_ready_pending() : m.grading_queue_send_ready({ count: ready })
	);
	const menuLabel = $derived(
		pending ? m.pages_more_actions() : `${m.pages_more_actions()}: ${sendLabel}`
	);
</script>

{#if !readOnly}
	<div class="hidden shrink-0 items-center gap-1 min-[900px]:flex">
		<AppTooltip text={m.assignments_auto()} placement="bottom">
			{#snippet trigger(attributes)}
				<span {...attributes} class="inline-flex">
					<button
						type="button"
						onclick={onAutoAssign}
						disabled={autoDisabled}
						aria-label={m.assignments_auto()}
						class={navbarSecondaryButton}
					>
						<WandSparklesIcon class="size-4" aria-hidden="true" />
						<span class="hidden min-[1120px]:inline">{m.assignments_auto()}</span>
					</button>
				</span>
			{/snippet}
		</AppTooltip>
		<AppTooltip text={sendLabel} placement="bottom">
			{#snippet trigger(attributes)}
				<span {...attributes} class="inline-flex">
					<button
						type="button"
						onclick={onSendReady}
						disabled={readyDisabled}
						aria-label={sendLabel}
						class={navbarPrimaryButton}
					>
						{#if sendingAll}
							<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
						{:else}
							<SendIcon class="size-4" aria-hidden="true" />
						{/if}
						<span
							aria-hidden="true"
							class="min-w-4 rounded-full bg-primary-500 px-1 text-center font-display text-[0.6875rem] leading-4 text-primary-contrast-500 min-[1120px]:hidden"
							class:opacity-0={pending}
						>
							{pending ? '' : formatNumber(ready)}
						</span>
						<span class="hidden min-[1120px]:inline">{sendLabel}</span>
					</button>
				</span>
			{/snippet}
		</AppTooltip>
	</div>

	<div class="min-[900px]:hidden">
		<AppMenu
			triggerTitle={m.pages_more_actions()}
			triggerAriaLabel={menuLabel}
			triggerClass={navbarSecondaryButton}
			triggerDisabled={pending || (autoDisabled && readyDisabled)}
			contentClass="w-64 p-1"
			positioning={{ placement: 'bottom-end' }}
		>
			{#snippet trigger()}
				<EllipsisVerticalIcon class="size-4" aria-hidden="true" />
				<span
					aria-hidden="true"
					class="min-w-4 rounded-full bg-primary-500 px-1 text-center font-display text-[0.6875rem] leading-4 text-primary-contrast-500"
					class:opacity-0={pending}
				>
					{pending ? '' : formatNumber(ready)}
				</span>
			{/snippet}
			<AppMenuItem onclick={onAutoAssign} disabled={autoDisabled} class="flex items-center gap-2">
				<WandSparklesIcon class="size-4" aria-hidden="true" />
				{m.assignments_auto()}
			</AppMenuItem>
			<AppMenuItem onclick={onSendReady} disabled={readyDisabled} class="flex items-center gap-2">
				{#if sendingAll}
					<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
				{:else}
					<SendIcon class="size-4" aria-hidden="true" />
				{/if}
				{sendLabel}
			</AppMenuItem>
		</AppMenu>
	</div>
{/if}
