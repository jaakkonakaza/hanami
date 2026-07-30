import { createContext, onDestroy } from 'svelte';

/** Live-only navbar behavior that is intentionally absent from serialized page data. */

export class Navbar {
	keyboardHelp: (() => void) | null = $state(null);
}

const [getNavbar, setNavbar] = createContext<Navbar>();
export { setNavbar };

export function useNavbarKeyboardHelp(open: () => void) {
	let navbar: Navbar;
	try {
		navbar = getNavbar();
	} catch {
		return;
	}
	navbar.keyboardHelp = open;
	onDestroy(() => {
		if (navbar.keyboardHelp === open) navbar.keyboardHelp = null;
	});
}
