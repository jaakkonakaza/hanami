import type { FilePreview } from '$lib/files/models';

export type AnnotatedFile = FilePreview & {
	fileId: string;
	filename: string;
};
