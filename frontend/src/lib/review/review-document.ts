import {
	annotationId,
	contentMarkdown,
	isEmptyAnnotation,
	isStaffOnly,
	regionOf,
	tone
} from '$lib/annotations/annotations';
import type { Annotation, Document } from '$lib/documents/schema';
import { mapNonEmptyAnnotations } from './fingerprint';
import { fileKey, parseFileKey, type FileRef } from '$lib/submissions/model/file-ref';

export const countNonEmptyAnnotations = (annotations: Annotation[] | undefined): number =>
	annotations?.filter((annotation) => !isEmptyAnnotation(annotation)).length ?? 0;

export const nonEmptyAnnotationEntries = (
	fileAnnotations: Record<string, Annotation[]>
): Record<string, Annotation[]> =>
	Object.fromEntries(
		Object.entries(fileAnnotations).filter(([, annotations]) => annotations.length > 0)
	);

export const parseFileKeySafely = (key: string): FileRef | null => {
	try {
		return parseFileKey(key);
	} catch {
		return null;
	}
};

export const reviewDocumentFingerprint = (document: Document): string => {
	const blocks = document.blocks.map((block) =>
		block.type === 'file'
			? ['file', block.id, fileKey(block.ref)]
			: ['comment', block.id, block.content, block.staffOnly ?? false]
	);
	const annotations = mapNonEmptyAnnotations(document.fileAnnotations, (annotation) => [
		annotationId(annotation),
		regionOf(annotation),
		contentMarkdown(annotation),
		tone(annotation),
		isStaffOnly(annotation)
	]);
	return JSON.stringify([blocks, annotations]);
};
