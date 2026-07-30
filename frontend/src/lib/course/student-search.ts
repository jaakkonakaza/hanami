import * as v from 'valibot';
import { TAG_SLUG } from './course-configuration-validation';

/** Maximum number of students a show-all interaction may aggregate. */
export const MAX_STUDENT_SEARCH_LIMIT = 1000;

/** Maximum number of students carried by one backend response. */
export const MAX_STUDENT_SEARCH_PAGE_SIZE = 50;

export const MAX_STUDENT_SEARCH_QUERY_CHARS = 100;
export const MAX_STUDENT_SEARCH_TAGS = 256;

export const studentSearchQuerySchema = v.pipe(
	v.string(),
	v.maxLength(MAX_STUDENT_SEARCH_QUERY_CHARS)
);
export const studentSearchTagSchema = v.pipe(v.string(), v.regex(TAG_SLUG));
export const studentSearchTagsSchema = v.pipe(
	v.array(studentSearchTagSchema),
	v.maxLength(MAX_STUDENT_SEARCH_TAGS),
	v.check((tags) => new Set(tags).size === tags.length, 'Student search tags must be unique')
);
export const studentSearchLimitSchema = v.pipe(
	v.number(),
	v.integer(),
	v.minValue(1),
	v.maxValue(MAX_STUDENT_SEARCH_LIMIT)
);
