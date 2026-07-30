import { urlSafeBase64CursorSchema } from '$lib/http/pagination-schema';

export const GRADING_PAGE_LIMIT = 50;
export const GRADING_PAGE_MAX_LIMIT = 100;
export const GRADING_CURSOR_MAX_CHARS = 512;
export const READY_ASSESSMENT_PAGE_LIMIT = 20;

export const gradingCursorSchema = urlSafeBase64CursorSchema(GRADING_CURSOR_MAX_CHARS);

export function appendUniquePage<T, K>(current: T[], incoming: T[], key: (item: T) => K): T[] {
	const merged = new Map(current.map((item) => [key(item), item]));
	for (const item of incoming) merged.set(key(item), item);
	return [...merged.values()];
}
