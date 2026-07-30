import { positiveSafeIntegerCursorSchema } from '$lib/http/pagination-schema';

export const COURSE_PAGE_LIMIT = 100;
export const COURSE_PAGE_MAX_LIMIT = 200;
export const courseCursorSchema = positiveSafeIntegerCursorSchema;
