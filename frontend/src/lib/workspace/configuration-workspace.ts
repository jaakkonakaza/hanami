import type { TransitionConfig } from 'svelte/transition';
import { WORKSPACE_PANEL_TRANSITION_MS } from './workspace-shell';

export function configurationEditorEntrance(_node: Element, wide: boolean): TransitionConfig {
	if (wide) return { duration: 0 };
	return {
		duration: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 240,
		easing: (progress) => 1 - Math.pow(1 - progress, 3),
		css: (progress) => `transform: translateX(${(1 - progress) * 100}%)`
	};
}

export async function waitForConfigurationEditorExit(): Promise<void> {
	if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
	await new Promise((resolve) => window.setTimeout(resolve, WORKSPACE_PANEL_TRANSITION_MS));
}
