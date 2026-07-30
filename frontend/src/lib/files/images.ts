const IMAGE_MIMES: Readonly<Record<string, string>> = {
	png: 'image/png',
	jpg: 'image/jpeg',
	jpeg: 'image/jpeg',
	gif: 'image/gif',
	webp: 'image/webp',
	svg: 'image/svg+xml'
};

export function isImageFilename(filename: string): boolean {
	const extension = filename.split('.').pop()?.toLowerCase() ?? '';
	return extension in IMAGE_MIMES;
}

export function mimeForImageFilename(filename: string): string {
	const extension = filename.split('.').pop()?.toLowerCase() ?? '';
	return IMAGE_MIMES[extension] ?? 'application/octet-stream';
}
