import { getContext, setContext } from 'svelte';

export type ToolRailSide = 'left' | 'right';

const TOOL_RAIL = Symbol('tool-rail');

export function provideToolRailSide(side: () => ToolRailSide): void {
	setContext(TOOL_RAIL, side);
}

/**
 * Falls back to a right-side rail so a button can render in isolation; inside a
 * `ToolRail` the side always comes from context.
 */
export function getToolRailSide(): () => ToolRailSide {
	return getContext<(() => ToolRailSide) | undefined>(TOOL_RAIL) ?? (() => 'right');
}
