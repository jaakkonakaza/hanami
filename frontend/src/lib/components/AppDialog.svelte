<script lang="ts">
	import XIcon from '@lucide/svelte/icons/x';
	import { Dialog, Portal } from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import { floatingSurfaceClass } from '$lib/components/floating-surface';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import { handleDialogDefaultAction } from '$lib/utils/keyboard-shortcuts';

	// Dialogs close on outside click or Escape unless the caller disables those paths.
	let {
		open = true,
		onclose,
		title,
		titleHidden = false,
		description,
		icon,
		headerActions,
		showClose = false,
		size = 'md',
		align = 'center',
		closeOnInteractOutside = true,
		closeOnEscape = true,
		onDefaultAction,
		defaultActionDisabled = false,
		returnFocus,
		positionerClass,
		panelClass,
		bodyClass = 'p-5',
		footerClass,
		footer,
		children
	}: {
		/** Controlled state. Conditionally mounted dialogs can leave this true. */
		open?: boolean;
		/** Called for Escape, outside click, or the close button. */
		onclose?: () => void;
		/** Accessible title, rendered visually unless `titleHidden`. */
		title: string;
		titleHidden?: boolean;
		description?: string;
		icon?: Snippet;
		/** Optional status or low-emphasis actions rendered before the close button. */
		headerActions?: Snippet;
		showClose?: boolean;
		size?: 'md' | 'lg';
		align?: 'center' | 'top';
		closeOnInteractOutside?: boolean;
		closeOnEscape?: boolean;
		onDefaultAction?: () => void;
		defaultActionDisabled?: boolean;
		/** Focus target after a conditionally mounted dialog closes. */
		returnFocus?: HTMLElement | null;
		/** Positioner classes for layouts such as bottom sheets or small-screen full pages. */
		positionerClass?: string;
		/** Dialog-panel geometry beyond the shared size, height, and overflow rules. */
		panelClass?: string;
		/** Body layout and padding. The body is the dialog's only scrolling region. */
		bodyClass?: string;
		/** Layout classes for the shared bordered footer. */
		footerClass?: string;
		footer?: Snippet;
		children?: Snippet;
	} = $props();

	let capturedReturnFocus: HTMLElement | null = null;
</script>

<!-- Unmount closed dialogs to prevent programmatic clicks on portal controls. The content attachment handles focus restoration. -->
{#if open}
	<Dialog
		{open}
		onOpenChange={(e) => {
			if (!e.open) {
				onclose?.();
				queueMicrotask(() => returnFocus?.focus());
			}
		}}
		{closeOnEscape}
		{closeOnInteractOutside}
		restoreFocus={false}
	>
		<Portal>
			<Dialog.Backdrop class="fixed inset-0 z-50 bg-surface-950/60" />
			<Dialog.Positioner
				class={cn(
					'fixed inset-0 z-50 flex justify-center',
					align === 'top' ? 'items-start px-4 pt-[15vh]' : 'items-center p-6',
					positionerClass
				)}
			>
				<Dialog.Content
					class={cn(
						floatingSurfaceClass,
						'flex max-h-[calc(100dvh-3rem)] w-full flex-col overflow-hidden rounded-2xl outline-none',
						size === 'lg' ? 'max-w-2xl' : 'max-w-md',
						panelClass
					)}
					tabindex={-1}
					onkeydown={(event) => {
						if (onDefaultAction && !defaultActionDisabled) {
							handleDialogDefaultAction(event, onDefaultAction);
						}
					}}
					{@attach (node) => {
						if (open && !node.contains(document.activeElement)) {
							capturedReturnFocus =
								returnFocus ??
								(document.activeElement instanceof HTMLElement ? document.activeElement : null);
							node.focus();
						}
						return () => {
							const target = returnFocus ?? capturedReturnFocus;
							if (target?.isConnected) queueMicrotask(() => target.focus());
						};
					}}
				>
					{#if titleHidden}
						<Dialog.Title class="sr-only">{title}</Dialog.Title>
					{:else}
						<div class="flex shrink-0 items-center gap-3 border-b border-surface-300-700 px-5 py-4">
							{#if icon}
								<div
									class="flex size-8 shrink-0 items-center justify-center rounded-lg bg-primary-100-900 text-primary-700-300"
								>
									{@render icon()}
								</div>
							{/if}
							<div class="min-w-0 flex-1">
								<!-- Dialog.Title renders a div, so heading styles do not apply. Set the display font here. -->
								<Dialog.Title class="font-display text-lg font-semibold dark:text-surface-100"
									>{title}</Dialog.Title
								>
								{#if description}
									<Dialog.Description class="mt-0.5 text-sm text-surface-700-300">
										{description}
									</Dialog.Description>
								{/if}
							</div>
							{@render headerActions?.()}
							{#if showClose}
								<Dialog.CloseTrigger
									type="button"
									aria-label={m.dialog_close()}
									title={m.dialog_close()}
									class="touch-target -my-1 -mr-1 btn-icon shrink-0 preset-tonal btn-icon-sm"
								>
									<XIcon class="size-4" />
								</Dialog.CloseTrigger>
							{/if}
						</div>
					{/if}
					{#if titleHidden && description}
						<Dialog.Description class="text-sm text-surface-700 dark:text-surface-400">
							{description}
						</Dialog.Description>
					{/if}
					{#if children}
						<div class={cn('min-h-0 flex-1 overflow-y-auto', bodyClass)}>
							{@render children()}
						</div>
					{/if}
					{#if footer}
						<div class={cn('shrink-0 border-t border-surface-300-700 px-5 py-4', footerClass)}>
							{@render footer()}
						</div>
					{/if}
				</Dialog.Content>
			</Dialog.Positioner>
		</Portal>
	</Dialog>
{/if}
