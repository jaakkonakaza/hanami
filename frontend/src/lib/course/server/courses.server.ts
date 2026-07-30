import { throwBackendError } from '$lib/server/http-error';
import { getLocale } from '$lib/paraglide/runtime';
import type { FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	createBackendServiceClient,
	validateBackendData
} from '$lib/server/backend-client';
import * as v from 'valibot';
import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
import { parseCourseStructure, type Week } from '$lib/course/model/progress';
import type {
	AllCourses,
	Course,
	CourseList,
	CourseResponse,
	PublicCourseResponse
} from '$lib/course/model/course';
import { safeLtiLoginUrl } from '$lib/auth/lti-login-url';
import {
	absoluteHttpUrlSchema,
	httpOriginSchema,
	positiveSafeIntegerSchema
} from '$lib/http/runtime-schema';
import { boundedPageItems, nullablePageCursor } from '$lib/http/pagination-schema';
import { courseCursorSchema, COURSE_PAGE_MAX_LIMIT } from '$lib/course/course-pagination';
import {
	getCourses as getCoursesOperation,
	getCoursesAll,
	getCoursesAllSlug,
	getCoursesBySlugSlug,
	getCoursesCourseIdCatalog,
	getCoursesCourseIdLangSnapshot,
	getCoursesCourseIdStaff
} from '$lib/server/generated/backend-api';
import {
	configuredGradersSchema,
	courseLanguagesSchema,
	highlightLanguagesSchema
} from './course-response-schema.server';
import {
	COURSE_CONFIGURATION_LIMITS,
	COURSE_SLUG
} from '$lib/course/course-configuration-validation';

const courseSchema = v.object({
	id: positiveSafeIntegerSchema,
	slug: v.pipe(v.string(), v.regex(COURSE_SLUG)),
	name: v.pipe(v.string(), v.nonEmpty(), v.maxLength(COURSE_CONFIGURATION_LIMITS.nameChars)),
	languages: courseLanguagesSchema,
	highlightLanguages: highlightLanguagesSchema,
	role: v.picklist(['STUDENT', 'ASSISTANT', 'TEACHER']),
	available: v.boolean()
});

const courseListSchema = v.object({
	aplusUrl: httpOriginSchema,
	courses: boundedPageItems(courseSchema, COURSE_PAGE_MAX_LIMIT),
	nextCursor: nullablePageCursor(courseCursorSchema)
});

const availableCourseSchema = v.object({
	id: positiveSafeIntegerSchema,
	slug: v.pipe(v.string(), v.regex(COURSE_SLUG)),
	name: v.pipe(v.string(), v.nonEmpty(), v.maxLength(COURSE_CONFIGURATION_LIMITS.nameChars)),
	languages: courseLanguagesSchema,
	ltiLoginUrl: v.nullable(absoluteHttpUrlSchema)
});

const allCoursesSchema = v.pipe(
	v.object({
		aplusUrl: httpOriginSchema,
		courses: boundedPageItems(availableCourseSchema, COURSE_PAGE_MAX_LIMIT),
		nextCursor: nullablePageCursor(courseCursorSchema)
	}),
	v.check(
		(value) =>
			value.courses.every(
				(course) =>
					course.ltiLoginUrl === null ||
					safeLtiLoginUrl(course.ltiLoginUrl, value.aplusUrl) !== null
			),
		'LTI login URLs must use the configured A+ origin and endpoint'
	)
);

const courseResponseSchema = v.object({
	aplusUrl: httpOriginSchema,
	course: courseSchema
});

const publicCourseResponseSchema = v.pipe(
	v.object({
		aplusUrl: httpOriginSchema,
		course: availableCourseSchema
	}),
	v.check(
		(value) =>
			value.course.ltiLoginUrl === null ||
			safeLtiLoginUrl(value.course.ltiLoginUrl, value.aplusUrl) !== null,
		'LTI login URL must use the configured A+ origin and endpoint'
	)
);

export type CoursePageOptions = {
	cursor?: string;
	limit?: number;
	search?: string;
};

export async function getCourses(
	ctx: FetchContext,
	options: CoursePageOptions = {}
): Promise<CourseList> {
	const { data, error, response } = await backendOperation(
		getCoursesOperation({
			client: createBackendClient(ctx),
			query: {
				cursor: options.cursor,
				limit: options.limit,
				q: options.search
			}
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseListSchema, data));
}

export async function getAllCourses(
	ctx: FetchContext,
	options: CoursePageOptions = {}
): Promise<AllCourses> {
	const { data, error, response } = await backendOperation(
		getCoursesAll({
			client: createBackendServiceClient(ctx),
			query: {
				cursor: options.cursor,
				limit: options.limit,
				q: options.search
			}
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(allCoursesSchema, data));
}

export async function getPublicCourseBySlug(
	ctx: FetchContext,
	slug: string
): Promise<PublicCourseResponse | undefined> {
	const { data, error, response } = await backendOperation(
		getCoursesAllSlug({
			client: createBackendServiceClient(ctx),
			path: { slug }
		})
	);
	if (!data && response.status === 404) return undefined;
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(publicCourseResponseSchema, data));
}

export async function getCourseLtiLoginUrl(
	ctx: FetchContext,
	slug: string
): Promise<string | null | undefined> {
	const response = await getPublicCourseBySlug(ctx, slug);
	return response ? safeLtiLoginUrl(response.course.ltiLoginUrl, response.aplusUrl) : undefined;
}

export async function getCourse(
	ctx: FetchContext,
	courseId: string | number
): Promise<CourseResponse> {
	const parsedCourseId =
		typeof courseId === 'string' && /^[1-9]\d*$/.test(courseId) ? Number(courseId) : courseId;
	const courseIdResult = v.safeParse(positiveSafeIntegerSchema, parsedCourseId);
	if (!courseIdResult.success) {
		throw new TypeError('Course ID must be a positive safe integer');
	}
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdCatalog({
			client: createBackendClient(ctx),
			path: { courseId: courseIdResult.output }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseResponseSchema, data));
}

export async function getCourseBySlug(ctx: FetchContext, slug: string): Promise<CourseResponse> {
	const { data, error, response } = await backendOperation(
		getCoursesBySlugSlug({
			client: createBackendClient(ctx),
			path: { slug }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseResponseSchema, data));
}

export async function getCourseStaff(
	ctx: FetchContext,
	courseId: number
): Promise<ConfiguredGraderView[]> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdStaff({
			client: createBackendClient(ctx),
			path: { courseId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(configuredGradersSchema, data));
}

export async function getCourseWeeks(
	ctx: FetchContext,
	courseId: number,
	lang: string
): Promise<Week[]> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdLangSnapshot({
			client: createBackendClient(ctx),
			path: { courseId, lang }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => parseCourseStructure(data));
}

export function courseLang(course: Course): string {
	const locale = getLocale();
	if (course.languages.includes(locale)) return locale;
	const fallback = course.languages[0];
	if (!fallback) {
		throwBackendError(500, `Course ${course.slug} has no languages configured`);
	}
	return fallback;
}
