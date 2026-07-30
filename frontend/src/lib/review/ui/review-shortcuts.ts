import {
	handleShortcut,
	isEditableTarget,
	matchesShortcut,
	shortcuts
} from '$lib/utils/keyboard-shortcuts';

type ReviewShortcutOptions = {
	isMac: boolean;
	save: () => void;
	toggleStudentSwitcher: () => void;
	toggleQuickOpen: () => void;
	editSarif: () => void;
	undo: () => void;
	redo: () => void;
	showHelp: () => void;
	focusFilter: () => void;
};

export function handleReviewShortcut(event: KeyboardEvent, options: ReviewShortcutOptions): void {
	if (handleShortcut(event, shortcuts.save, options.save)) return;
	if (handleShortcut(event, shortcuts.switchStudent, options.toggleStudentSwitcher)) return;
	if (handleShortcut(event, shortcuts.quickOpen, options.toggleQuickOpen)) return;
	if (handleShortcut(event, shortcuts.editSarif, options.editSarif)) return;
	if (event.metaKey || event.ctrlKey) {
		const nativeField =
			event.target instanceof HTMLElement && event.target.closest('input, textarea') !== null;
		if (event.isComposing || nativeField) return;
		const redo =
			matchesShortcut(event, shortcuts.redo) ||
			(!options.isMac && matchesShortcut(event, { key: 'y', primary: true }));
		if (redo || matchesShortcut(event, shortcuts.undo)) {
			event.preventDefault();
			if (redo) options.redo();
			else options.undo();
		}
		return;
	}
	if (event.altKey || isEditableTarget(event.target)) return;
	if (event.key === '?') {
		event.preventDefault();
		options.showHelp();
	} else if (event.key === '/') {
		event.preventDefault();
		options.focusFilter();
	}
}
