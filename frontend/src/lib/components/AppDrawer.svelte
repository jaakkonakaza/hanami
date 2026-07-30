<script lang="ts">
	import * as drawer from '@zag-js/drawer';
	import { useMachine, normalizeProps, portal } from '@zag-js/svelte';
	import XIcon from '@lucide/svelte/icons/x';
	import { onDestroy, tick, type Snippet } from 'svelte';
	import { m } from '$lib/paraglide/messages';

	type Placement = 'left' | 'right' | 'top' | 'bottom';

	let {
		open = $bindable(false),
		onOpenChange,
		placement = 'left',
		title,
		children
	}: {
		open?: boolean;
		onOpenChange?: (open: boolean) => void;
		placement?: Placement;
		title: string;
		children: Snippet;
	} = $props();

	const swipeByPlacement = {
		left: 'start',
		right: 'end',
		top: 'up',
		bottom: 'down'
	} as const;

	const id = $props.id();
	let returnFocusElement: HTMLElement | null = null;
	let previouslyOpen = false;
	let destroyed = false;

	onDestroy(() => {
		destroyed = true;
	});

	$effect(() => {
		if (open && !previouslyOpen) {
			returnFocusElement =
				document.activeElement instanceof HTMLElement ? document.activeElement : null;
		} else if (!open && previouslyOpen) {
			const target = returnFocusElement;
			void tick().then(() => {
				if (!destroyed && !open && target?.isConnected) target.focus();
			});
		}
		previouslyOpen = open;
	});

	const service = useMachine(drawer.machine, () => ({
		id,
		open,
		restoreFocus: false,
		swipeDirection: swipeByPlacement[placement],
		onOpenChange: (details) => {
			open = details.open;
			onOpenChange?.(details.open);
		}
	}));

	const api = $derived(drawer.connect(service, normalizeProps));
</script>

{#if api.open}
	<div use:portal>
		<div
			{...api.getBackdropProps()}
			class="drawer-backdrop fixed inset-0 z-40 bg-surface-950/60 backdrop-blur-sm"
		></div>
		<div {...api.getPositionerProps()} class="fixed inset-0 z-40 flex">
			<div
				{...api.getContentProps({ draggable: false })}
				class="drawer-content drawer-content--{placement} flex h-full w-[85vw] max-w-sm flex-col border-surface-300-700 bg-surface-50-950 shadow-xl outline-none"
			>
				<div
					class="flex shrink-0 items-center justify-between border-b border-surface-300-700 px-4 py-3"
				>
					<h2 {...api.getTitleProps()} class="font-semibold dark:text-surface-100">
						{title}
					</h2>
					<button
						type="button"
						aria-label={m.dialog_close()}
						title={m.dialog_close()}
						onclick={() => api.setOpen(false)}
						class="touch-target btn-icon preset-tonal btn-icon-sm"
					>
						<XIcon class="size-4" />
					</button>
				</div>
				<div class="min-h-0 grow overflow-hidden">
					{@render children()}
				</div>
			</div>
		</div>
	</div>
{/if}

<style>
	.drawer-content {
		transition: transform 250ms ease;
	}
	.drawer-content--left {
		margin-right: auto;
		border-right-width: 1px;
		transform: translateX(-100%);
	}
	.drawer-content--right {
		margin-left: auto;
		transform: translateX(100%);
	}
	.drawer-content--top {
		width: 100%;
		max-width: none;
		height: auto;
		max-height: 85vh;
		margin-bottom: auto;
		border-bottom-width: 1px;
		transform: translateY(-100%);
	}
	.drawer-content--bottom {
		width: 100%;
		max-width: none;
		height: auto;
		max-height: 85vh;
		margin-top: auto;
		border-top-width: 1px;
		transform: translateY(100%);
	}
	.drawer-content[data-state='open'] {
		transform: translate3d(var(--drawer-translate-x, 0px), var(--drawer-translate-y, 0px), 0);
	}

	@media (prefers-reduced-motion: reduce) {
		.drawer-content {
			transition: none;
		}
	}
</style>
