export type UnsavedNavigation = {
	willUnload: boolean;
	cancel: () => void;
};

export type NavigationSaveStatus = 'idle' | 'saved' | 'unsaved' | 'saving' | 'error' | 'conflict';

const unsafeUnloadStatuses = new Set<NavigationSaveStatus>(['unsaved', 'saving', 'error']);

export function guardUnsavedNavigation(
	navigation: UnsavedNavigation,
	status: NavigationSaveStatus
): boolean {
	if (!navigation.willUnload) return false;
	if (unsafeUnloadStatuses.has(status)) navigation.cancel();
	return true;
}
