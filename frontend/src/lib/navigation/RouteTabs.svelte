<script lang="ts">
	import { Tabs } from '@skeletonlabs/skeleton-svelte';
	import type { LucideProps } from '@lucide/svelte';
	import { onDestroy, tick, type Component } from 'svelte';
	import type { Attachment } from 'svelte/attachments';
	import type { HTMLAnchorAttributes } from 'svelte/elements';
	import { cn } from '$lib/utils/tailwind';

	export type RouteTab = {
		value: string;
		href: string;
		label: string;
		icon: Component<LucideProps>;
	};

	let {
		label,
		items,
		active,
		onnavigate,
		class: className
	}: {
		label: string | undefined;
		items: RouteTab[];
		active: string;
		onnavigate: (href: string) => void;
		class?: string;
	} = $props();

	let navigationTimer: ReturnType<typeof setTimeout> | undefined;
	let displayedActive = $derived(active);

	function reveal(navigation: HTMLElement, value: string) {
		if (navigation.scrollWidth <= navigation.clientWidth) return;

		const trigger = Array.from(navigation.querySelectorAll<HTMLElement>('[data-route-tab]')).find(
			(element) => element.dataset.routeTab === value
		);

		if (!trigger) return;

		const navigationRect = navigation.getBoundingClientRect();
		const triggerRect = trigger.getBoundingClientRect();
		const inset = 12;

		if (triggerRect.left < navigationRect.left + inset) {
			navigation.scrollLeft += triggerRect.left - navigationRect.left - inset;
		} else if (triggerRect.right > navigationRect.right - inset) {
			navigation.scrollLeft += triggerRect.right - navigationRect.right + inset;
		}
	}

	function revealActiveTab(value: string): Attachment<HTMLElement> {
		return (navigation) => {
			reveal(navigation, value);
			void tick().then(() => reveal(navigation, value));
		};
	}

	function scheduleNavigation(href: string, value: string) {
		displayedActive = value;

		if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
			onnavigate(href);
			return;
		}

		clearTimeout(navigationTimer);
		navigationTimer = setTimeout(() => onnavigate(href), 170);
	}

	onDestroy(() => clearTimeout(navigationTimer));
</script>

<nav
	{@attach revealActiveTab(displayedActive)}
	aria-label={label}
	class={cn('[scrollbar-width:none] [&::-webkit-scrollbar]:hidden', className)}
>
	<Tabs value={displayedActive} activationMode="manual" navigate={() => undefined}>
		<Tabs.List class="relative mb-0! flex gap-1 border-b-0! pb-0!">
			{#each items as item (item.value)}
				<Tabs.Trigger value={item.value}>
					{#snippet element(attributes)}
						{@const anchorAttributes = attributes as HTMLAnchorAttributes}
						<a
							{...anchorAttributes}
							href={item.href}
							data-route-tab={item.value}
							onclick={(event) => {
								anchorAttributes.onclick?.(event);
								if (
									event.button === 0 &&
									!event.metaKey &&
									!event.ctrlKey &&
									!event.shiftKey &&
									!event.altKey
								) {
									event.preventDefault();
									scheduleNavigation(item.href, item.value);
								}
							}}
							class="relative flex h-10 items-center gap-1.5 px-3 py-0! text-sm whitespace-nowrap text-surface-700 transition-colors hover:text-surface-900 data-[selected]:text-surface-900 dark:text-surface-400 dark:hover:text-surface-200 dark:data-[selected]:text-surface-100"
						>
							<item.icon class="size-4 shrink-0" aria-hidden="true" />
							{item.label}
						</a>
					{/snippet}
				</Tabs.Trigger>
			{/each}
			<Tabs.Indicator
				class="bottom-0 h-0.5 [width:var(--width)] rounded-full bg-primary-500 motion-reduce:[--transition-duration:0ms]"
			/>
		</Tabs.List>
	</Tabs>
</nav>
