import type { Snippet } from 'svelte';

export const WORKSPACE_PANEL_TRANSITION_MS = 260;

type WorkspacePanelOverflow = 'auto' | 'hidden' | 'visible';
type WorkspacePanelUnit = 'px' | 'percent';

type WorkspacePanelSize = {
	initial: number;
	default: number;
	min: number;
	max: number;
	unit: WorkspacePanelUnit;
	minPixels?: number;
	maxPixels?: number;
	onPersist?: (value: number) => void;
	collapse?: {
		thresholdPixels: number;
		onCollapse: () => void;
	};
};

export type WorkspacePanelDefinition = {
	id: string;
	label: string;
	content: Snippet;
	visible?: boolean;
	overflow?: WorkspacePanelOverflow;
	size?: WorkspacePanelSize;
	transition?: 'slide-horizontal' | 'slide-horizontal-left' | 'slide-horizontal-right';
	class?: string;
};
