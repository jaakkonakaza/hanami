<script lang="ts">
	import { type Snippet, untrack } from 'svelte';
	import type { TransitionConfig } from 'svelte/transition';
	import type { DividerJunction } from '$lib/components/divider-junction.svelte';
	import { cn } from '$lib/utils/tailwind';
	import { WORKSPACE_PANEL_TRANSITION_MS, type WorkspacePanelDefinition } from './workspace-shell';
	import WorkspaceDivider from './WorkspaceDivider.svelte';
	import ScrollRegion from './ScrollRegion.svelte';

	let {
		panels,
		mobile,
		junction,
		junctionPanelId,
		class: className
	}: {
		panels: WorkspacePanelDefinition[];
		mobile?: Snippet;
		junction?: DividerJunction;
		junctionPanelId?: string;
		class?: string;
	} = $props();

	let container = $state<HTMLElement | null>(null);
	let containerWidth = $state(0);
	const sizes = $state<Record<string, number>>(
		untrack(() =>
			Object.fromEntries(
				panels.filter((panel) => panel.size).map((panel) => [panel.id, panel.size!.initial])
			)
		)
	);
	const collapsePreviews = $state<Record<string, boolean>>({});

	/** Exactly one visible panel must absorb the leftover width; the others are explicitly sized. */
	const visiblePanels = $derived.by(() => {
		const visible = panels.filter((panel) => panel.visible !== false);
		const fill = visible.filter((panel) => panel.size === undefined).length;
		if (fill !== 1) {
			throw new Error(`WorkspaceShell requires exactly one visible fill panel, got ${fill}`);
		}
		return visible;
	});

	function containerAttachment(node: HTMLElement) {
		container = node;
		containerWidth = node.getBoundingClientRect().width;
		let frame: number | null = null;
		const observer = new ResizeObserver(([entry]) => {
			const width = entry?.contentRect.width ?? node.getBoundingClientRect().width;
			if (frame !== null) cancelAnimationFrame(frame);
			frame = requestAnimationFrame(() => {
				frame = null;
				if (container === node && Math.abs(containerWidth - width) >= 0.5) {
					containerWidth = width;
				}
			});
		});
		observer.observe(node);
		return () => {
			observer.disconnect();
			if (frame !== null) cancelAnimationFrame(frame);
			if (container === node) {
				container = null;
				containerWidth = 0;
			}
		};
	}

	function minimum(panel: WorkspacePanelDefinition): number {
		const size = panel.size;
		if (!size) return 0;
		if (size.unit !== 'percent' || !size.minPixels) return size.min;
		const width = containerWidth;
		return width > 0 ? Math.max(size.min, (size.minPixels / width) * 100) : size.min;
	}

	function maximum(panel: WorkspacePanelDefinition): number {
		const size = panel.size;
		if (!size) return 0;
		if (size.unit !== 'percent' || !size.maxPixels) return size.max;
		const width = containerWidth;
		return width > 0 ? Math.min(size.max, (size.maxPixels / width) * 100) : size.max;
	}

	function clamp(panel: WorkspacePanelDefinition, value: number): number {
		const size = panel.size;
		if (!size) return value;
		return Math.min(maximum(panel), Math.max(minimum(panel), value));
	}

	function panelValue(panel: WorkspacePanelDefinition): number {
		const size = panel.size;
		if (!size) return 0;
		return collapsePreviews[panel.id] ? 0 : clamp(panel, sizes[panel.id] ?? size.initial);
	}

	function panelStyle(panel: WorkspacePanelDefinition): string | undefined {
		const size = panel.size;
		if (!size) return;
		const width = `--workspace-panel-size: ${panelValue(panel)}${size.unit === 'px' ? 'px' : '%'}`;
		return size.minPixels && !collapsePreviews[panel.id]
			? `${width}; --workspace-panel-min-width: ${size.minPixels}px`
			: width;
	}

	function panelTransition(node: HTMLElement, panel: WorkspacePanelDefinition): TransitionConfig {
		if (
			!panel.transition?.startsWith('slide-horizontal') ||
			window.matchMedia('(prefers-reduced-motion: reduce)').matches
		) {
			return { duration: 0 };
		}
		const styles = getComputedStyle(node);
		const width = node.getBoundingClientRect().width;
		const minWidth = Number.parseFloat(styles.minWidth) || 0;
		const direction = panel.transition === 'slide-horizontal-left' ? -1 : 1;
		return {
			duration: WORKSPACE_PANEL_TRANSITION_MS,
			easing: (progress) => 1 - Math.pow(1 - progress, 3),
			css: (progress, inverse) =>
				`width: ${width * progress}px; min-width: ${minWidth * progress}px; transform: translateX(${width * inverse * direction}px)`
		};
	}

	function controllingPanel(boundaryIndex: number): {
		panel: WorkspacePanelDefinition;
		direction: 1 | -1;
	} {
		const previous = visiblePanels[boundaryIndex - 1];
		const next = visiblePanels[boundaryIndex];
		if (previous?.size) return { panel: previous, direction: 1 };
		if (!next?.size) throw new Error('WorkspaceShell requires exactly one fill panel');
		return { panel: next, direction: -1 };
	}

	function panelElement(panel: WorkspacePanelDefinition): HTMLElement | null {
		if (!container) return null;
		return (Array.from(container.children).find(
			(child) => child instanceof HTMLElement && child.id === panel.id
		) ?? null) as HTMLElement | null;
	}

	function setFromClientX(
		panel: WorkspacePanelDefinition,
		direction: 1 | -1,
		clientX: number
	): void {
		const size = panel.size;
		const element = panelElement(panel);
		if (!size || !element || !container) return;
		const panelRect = element.getBoundingClientRect();
		const pixels = direction === 1 ? clientX - panelRect.left : panelRect.right - clientX;
		if (size.collapse) {
			collapsePreviews[panel.id] = pixels <= size.collapse.thresholdPixels;
			if (collapsePreviews[panel.id]) return;
		}
		const value =
			size.unit === 'percent' && containerWidth > 0 ? (pixels / containerWidth) * 100 : pixels;
		sizes[panel.id] = clamp(panel, value);
	}

	function isJunctionPanel(panel: WorkspacePanelDefinition): boolean {
		return junction !== undefined && panel.id === junctionPanelId;
	}

	function reset(panel: WorkspacePanelDefinition): void {
		if (!panel.size) return;
		collapsePreviews[panel.id] = false;
		sizes[panel.id] = clamp(panel, panel.size.default);
		panel.size.onPersist?.(sizes[panel.id]);
	}

	function persist(panel: WorkspacePanelDefinition): void {
		const size = panel.size;
		if (!size) return;
		if (collapsePreviews[panel.id]) {
			collapsePreviews[panel.id] = false;
			size.collapse?.onCollapse();
			return;
		}
		size.onPersist?.(sizes[panel.id] ?? size.initial);
	}

	function resizeWithKeyboard(
		event: KeyboardEvent,
		panel: WorkspacePanelDefinition,
		direction: 1 | -1
	): void {
		const size = panel.size;
		if (!size) return;
		const step = size.unit === 'px' ? 16 : 2;
		let next = sizes[panel.id] ?? size.initial;
		switch (event.key) {
			case 'ArrowLeft':
				event.preventDefault();
				next -= step * direction;
				break;
			case 'ArrowRight':
				event.preventDefault();
				next += step * direction;
				break;
			case 'Home':
				event.preventDefault();
				next = direction === 1 ? minimum(panel) : maximum(panel);
				break;
			case 'End':
				event.preventDefault();
				next = direction === 1 ? maximum(panel) : minimum(panel);
				break;
			default:
				return;
		}
		sizes[panel.id] = clamp(panel, next);
		size.onPersist?.(sizes[panel.id]);
	}

	$effect(() => {
		if (!junction || !junctionPanelId) return;
		for (let index = 1; index < visiblePanels.length; index += 1) {
			const controlled = controllingPanel(index);
			if (controlled.panel.id !== junctionPanelId) continue;
			return junction.registerColumns({
				setFromClientX: (clientX) =>
					setFromClientX(controlled.panel, controlled.direction, clientX),
				persist: () => persist(controlled.panel),
				reset: () => {
					const size = controlled.panel.size;
					if (!size) return;
					sizes[controlled.panel.id] = clamp(controlled.panel, size.default);
					size.onPersist?.(sizes[controlled.panel.id]);
				}
			});
		}
		return undefined;
	});
</script>

<div
	{@attach containerAttachment}
	class={cn(
		'flex min-h-0 w-full max-w-full flex-1 flex-col overflow-hidden md:flex-row',
		className
	)}
>
	{#each visiblePanels as panel, index (panel.id)}
		{#if index > 0}
			{@const controlled = controllingPanel(index)}
			<WorkspaceDivider
				label={controlled.panel.label}
				min={controlled.panel.size!.collapse ? 0 : minimum(controlled.panel)}
				max={maximum(controlled.panel)}
				value={panelValue(controlled.panel)}
				controls={`${visiblePanels[index - 1].id} ${panel.id}`}
				{junction}
				junctionPanel={isJunctionPanel(controlled.panel)}
				setFromClientX={(clientX) =>
					setFromClientX(controlled.panel, controlled.direction, clientX)}
				persist={() => persist(controlled.panel)}
				reset={() => reset(controlled.panel)}
				onKey={(event) => resizeWithKeyboard(event, controlled.panel, controlled.direction)}
			/>
		{/if}
		<div
			id={panel.id}
			role="group"
			aria-label={panel.label}
			style={panelStyle(panel)}
			transition:panelTransition={panel}
			class={cn(
				'relative flex min-h-0 w-full min-w-0 flex-col',
				panel.size
					? cn(
							'shrink-0 md:w-(--workspace-panel-size)',
							mobile && 'max-md:hidden',
							panel.size.minPixels &&
								!collapsePreviews[panel.id] &&
								'md:min-w-(--workspace-panel-min-width)'
						)
					: 'flex-1',
				panel.overflow === 'hidden' && 'overflow-hidden',
				panel.overflow === 'visible' && 'overflow-visible',
				panel.class
			)}
		>
			{#if panel.overflow === 'auto'}
				<ScrollRegion class="overscroll-y-contain">{@render panel.content()}</ScrollRegion>
			{:else}
				{@render panel.content()}
			{/if}
		</div>
	{/each}
</div>
{#if mobile}
	<div class="md:hidden">{@render mobile()}</div>
{/if}
