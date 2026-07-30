import { browser } from '$app/env';

export const cookieStore = {
	set(name: string, value: string): void {
		if (!browser) return;
		document.cookie = `${encodeURIComponent(name)}=${encodeURIComponent(value)}; path=/; max-age=31536000; samesite=lax`;
	}
};
