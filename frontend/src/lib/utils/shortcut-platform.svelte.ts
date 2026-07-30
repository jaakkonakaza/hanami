import { createContext } from 'svelte';

const [getShortcutPlatform, setShortcutPlatform] = createContext<() => boolean>();

export { setShortcutPlatform };

export function useShortcutPlatform(): () => boolean {
	try {
		return getShortcutPlatform();
	} catch {
		return () => false;
	}
}
