import type { Annotation } from '$lib/documents/schema';

/**
 * Builds the annotation part of an autosave or history fingerprint. Callers
 * control the projected fields and order. Empty lists are omitted so lazy
 * annotation initialization does not count as an edit.
 */
export function mapNonEmptyAnnotations<T>(
	fileAnnotations: Record<string, Annotation[]>,
	project: (annotation: Annotation) => T
): [string, T[]][] {
	return Object.entries(fileAnnotations)
		.filter(([, list]) => list.length > 0)
		.map(([key, list]) => [key, list.map(project)]);
}
