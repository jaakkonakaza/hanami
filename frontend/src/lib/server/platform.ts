export const isAppleUserAgent = (userAgent: string | null): boolean =>
	/Macintosh|Mac OS X|iPhone|iPad|iPod/i.test(userAgent ?? '');
