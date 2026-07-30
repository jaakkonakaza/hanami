export type Shortcut = {
	key: string;
	primary?: boolean;
	alt?: boolean;
	shift?: boolean;
};

type ShortcutMatchEvent = Pick<
	KeyboardEvent,
	'key' | 'metaKey' | 'ctrlKey' | 'altKey' | 'shiftKey'
>;

type ShortcutEvent = ShortcutMatchEvent &
	Pick<KeyboardEvent, 'repeat' | 'isComposing' | 'preventDefault'>;

type DialogDefaultActionEvent = ShortcutEvent & Pick<KeyboardEvent, 'defaultPrevented' | 'target'>;

const EDITABLE_TARGET_SELECTOR = 'input, textarea, select, [contenteditable]';
const DIALOG_NATIVE_ACTION_SELECTOR = `form, button, a, [role="combobox"], ${EDITABLE_TARGET_SELECTOR}`;

const keyLabels: Record<string, string> = {
	Enter: '⏎',
	Escape: 'Esc',
	ArrowUp: '↑',
	ArrowDown: '↓',
	ArrowLeft: '←',
	ArrowRight: '→',
	Backspace: '⌫'
};

export const shortcuts = {
	save: { key: 's', primary: true },
	switchStudent: { key: 'k', primary: true },
	quickOpen: { key: 'p', primary: true },
	openSettings: { key: '.', primary: true },
	editSarif: { key: 's', primary: true, shift: true },
	undo: { key: 'z', primary: true },
	redo: { key: 'z', primary: true, shift: true },
	selectPhrase: { key: 'Enter', primary: true },
	confirm: { key: 'Enter' },
	cancel: { key: 'Escape' },
	moveUp: { key: 'ArrowUp', alt: true },
	moveDown: { key: 'ArrowDown', alt: true }
} as const satisfies Record<string, Shortcut>;

export function formatShortcut(shortcut: Shortcut, isMac: boolean): string {
	const key =
		keyLabels[shortcut.key] ??
		(shortcut.key.length === 1 ? shortcut.key.toUpperCase() : shortcut.key);
	return [
		shortcut.shift ? '⇧' : '',
		shortcut.alt ? (isMac ? '⌥' : 'Alt') : '',
		shortcut.primary ? (isMac ? '⌘' : '^') : '',
		key
	].join('');
}

export function matchesShortcut(event: ShortcutMatchEvent, shortcut: Shortcut): boolean {
	return (
		event.key.toLowerCase() === shortcut.key.toLowerCase() &&
		(event.metaKey || event.ctrlKey) === Boolean(shortcut.primary) &&
		event.altKey === Boolean(shortcut.alt) &&
		event.shiftKey === Boolean(shortcut.shift)
	);
}

export function handleShortcut(
	event: ShortcutEvent,
	shortcut: Shortcut,
	action: () => void
): boolean {
	if (!matchesShortcut(event, shortcut)) return false;

	event.preventDefault();
	if (!event.repeat && !event.isComposing) action();
	return true;
}

export function handleDialogDefaultAction(
	event: DialogDefaultActionEvent,
	action: () => void
): boolean {
	if (event.defaultPrevented || !matchesShortcut(event, shortcuts.confirm)) return false;
	if (event.repeat || event.isComposing || !isDialogDefaultActionTarget(event.target)) return false;

	event.preventDefault();
	action();
	return true;
}

function isDialogDefaultActionTarget(target: EventTarget | null): boolean {
	if (typeof Element === 'undefined' || !(target instanceof Element)) return true;
	return target.closest(DIALOG_NATIVE_ACTION_SELECTOR) === null;
}

export function isEditableTarget(target: EventTarget | null): boolean {
	if (!(target instanceof Element)) return false;
	if (target instanceof HTMLElement && target.isContentEditable) return true;
	return target.closest(EDITABLE_TARGET_SELECTOR) !== null;
}

export function hasOpenDialog(root: { querySelector(selectors: string): Element | null }): boolean {
	return root.querySelector('[role="dialog"]:not([hidden])') !== null;
}
