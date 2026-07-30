import type { TreeViewMode } from '$lib/submissions/model/file-tree';
import type { TreeSortMode } from '$lib/utils/tree-view';

export type TreeSettings = {
	pane: 'files' | 'outline';
	view: TreeViewMode;
	sort: TreeSortMode;
	hideNoSubmissions: boolean;
	onlyCommented: boolean;
	onlyInDocument: boolean;
};

export const TREE_SETTINGS_DEFAULTS: TreeSettings = {
	pane: 'files',
	view: 'module',
	sort: 'course',
	hideNoSubmissions: false,
	onlyCommented: false,
	onlyInDocument: false
};

export const treeSettingsKey = () => 'hanami:tree-settings';
