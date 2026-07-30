import type { ParamMatcher } from '@sveltejs/kit';
import { validateCourseSlug } from '$lib/course/course-configuration-validation';

export const match: ParamMatcher = (param) => validateCourseSlug(param) === null;
