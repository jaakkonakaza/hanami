import * as v from 'valibot';
import type {
	ConfiguredGraderView,
	CourseConfigurationDiscoveryPage,
	CourseGrader,
	VersionedCourseConfiguration
} from '$lib/course/course-configuration-models';
import { parseCourseConfiguration } from '$lib/course/course-configuration-json';
import {
	absoluteHttpUrlSchema,
	nonNegativeSafeIntegerSchema,
	positiveSafeIntegerSchema
} from '$lib/http/runtime-schema';
import { boundedPageItems, nullablePageCursor } from '$lib/http/pagination-schema';
import { courseCursorSchema, COURSE_PAGE_MAX_LIMIT } from '$lib/course/course-pagination';
import type { SaveCourseSettingsResult } from '$lib/course/model/settings-outcome';
import { courseRefreshJobSchema, type CourseRefreshJob } from '$lib/course/model/course-refresh';
import type { FetchContext } from '$lib/server/backend';
import {
	backendFailure,
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import {
	deleteCoursesCourseIdSettings,
	getCourseConfigurations as getCourseConfigurationsOperation,
	getCourseConfigurationsCourseIdDraftContext,
	getCoursesCourseIdSettings,
	patchCoursesCourseIdSettings,
	postCourseConfigurations,
	postCourseConfigurationsCourseIdGraderProfile,
	postCourseConfigurationsCourseIdGraderProfiles,
	postCoursesCourseIdSettingsImport,
	postCoursesCourseIdSettingsRefresh,
	postCoursesCourseIdSettingsTemplatesRefresh
} from '$lib/server/generated/backend-api';
import {
	configuredGraderSchema,
	configuredGradersSchema,
	courseTagsSchema
} from './course-response-schema.server';

const templateCatalogStatusSchema = v.object({
	source: v.nullable(absoluteHttpUrlSchema),
	state: v.picklist(['UNCONFIGURED', 'READY', 'STALE', 'ERROR']),
	discoveredModules: nonNegativeSafeIntegerSchema,
	cachedModules: nonNegativeSafeIntegerSchema,
	failedModules: nonNegativeSafeIntegerSchema,
	lastSuccessfulCheckAt: v.nullable(positiveSafeIntegerSchema),
	errorCode: v.nullable(v.string()),
	effectiveExtensions: v.array(v.string())
});

const discoverySchema = v.object({
	id: positiveSafeIntegerSchema,
	name: v.string(),
	code: v.nullable(v.string()),
	htmlUrl: v.nullable(absoluteHttpUrlSchema),
	configured: v.boolean()
});

const discoveryPageSchema = v.object({
	courses: boundedPageItems(discoverySchema, COURSE_PAGE_MAX_LIMIT),
	nextCursor: nullablePageCursor(courseCursorSchema)
});

export async function getCourseConfigurations(
	ctx: FetchContext,
	options: { cursor?: string; limit?: number; search?: string } = {}
): Promise<CourseConfigurationDiscoveryPage> {
	const { data, error, response } = await backendOperation(
		getCourseConfigurationsOperation({
			client: createBackendClient(ctx),
			query: {
				cursor: options.cursor,
				limit: options.limit,
				q: options.search
			}
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(discoveryPageSchema, data));
}

function saveResult(
	data: unknown,
	backendError: unknown,
	response: Response
): SaveCourseSettingsResult {
	if (!data) {
		const failure = backendFailure(backendError, response);
		return {
			ok: false,
			...(response.status === 409 ? { conflict: true } : {}),
			error: failure.detail ?? failure.code,
			failure
		};
	}
	return {
		ok: true,
		settings: validateBackendData(response, () => parseCourseConfiguration(data))
	};
}

export async function saveCourseSettings(
	ctx: FetchContext,
	courseId: number,
	document: VersionedCourseConfiguration
): Promise<SaveCourseSettingsResult> {
	const { data, error, response } = await backendOperation(
		patchCoursesCourseIdSettings({
			client: createBackendClient(ctx),
			path: { courseId },
			body: document
		})
	);
	return saveResult(data, error, response);
}

export async function refreshCourseTags(
	ctx: FetchContext,
	courseId: number,
	revision: number
): Promise<CourseRefreshJob> {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdSettingsRefresh({
			client: createBackendClient(ctx),
			path: { courseId },
			body: { revision }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseRefreshJobSchema, data));
}

export async function importGradersCsv(
	ctx: FetchContext,
	courseId: number,
	revision: number,
	csv: string
): Promise<SaveCourseSettingsResult> {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdSettingsImport({
			client: createBackendClient(ctx),
			path: { courseId },
			headers: { 'If-Match': `"${revision}"` },
			body: csv
		})
	);
	return saveResult(data, error, response);
}

export async function deleteCourseSettings(
	ctx: FetchContext,
	courseId: number,
	revision: number
): Promise<
	{ ok: true } | { ok: false; error: string; failure: ReturnType<typeof backendFailure> }
> {
	const { error, response } = await backendOperation(
		deleteCoursesCourseIdSettings({
			client: createBackendClient(ctx),
			path: { courseId },
			headers: { 'If-Match': `"${revision}"` }
		})
	);
	if (response.ok) return { ok: true };
	const failure = backendFailure(error, response);
	return { ok: false, error: failure.detail ?? failure.code, failure };
}

export async function getGradersCsv(ctx: FetchContext, courseId: number): Promise<string> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdSettings({
			client: createBackendClient(ctx),
			path: { courseId },
			headers: { Accept: 'text/csv' },
			parseAs: 'text'
		})
	);
	if (typeof data !== 'string') {
		throw backendResponseError(error, response);
	}
	return data;
}

export async function getCourseSettings(
	ctx: FetchContext,
	courseId: number
): Promise<VersionedCourseConfiguration> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdSettings({
			client: createBackendClient(ctx),
			path: { courseId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => parseCourseConfiguration(data));
}

export async function getCourseDraftContext(ctx: FetchContext, courseId: number) {
	const { data, error, response } = await backendOperation(
		getCourseConfigurationsCourseIdDraftContext({
			client: createBackendClient(ctx),
			path: { courseId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () =>
		v.parse(
			v.object({
				tags: courseTagsSchema,
				ltiLoginUrl: v.nullable(absoluteHttpUrlSchema),
				templateStatus: v.nullable(templateCatalogStatusSchema)
			}),
			data
		)
	);
}

export async function resolveGraderProfile(
	ctx: FetchContext,
	courseId: number,
	email: string
): Promise<ConfiguredGraderView> {
	const { data, error, response } = await backendOperation(
		postCourseConfigurationsCourseIdGraderProfile({
			client: createBackendClient(ctx),
			path: { courseId },
			body: { email }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(configuredGraderSchema, data));
}

export async function getGraderProfiles(
	ctx: FetchContext,
	courseId: number,
	userIds: number[]
): Promise<ConfiguredGraderView[]> {
	const { data, error, response } = await backendOperation(
		postCourseConfigurationsCourseIdGraderProfiles({
			client: createBackendClient(ctx),
			path: { courseId },
			body: { userIds }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(configuredGradersSchema, data));
}

export type CourseConfigurationCreateInput = {
	courseId: number;
	copyFromCourseId: number | null;
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	listed: boolean;
	courseConfigUrl: string | null;
	visibleTagSlugs: string[];
	graders: CourseGrader[];
};

export async function createCourseConfiguration(
	ctx: FetchContext,
	body: CourseConfigurationCreateInput
) {
	const { data, error, response } = await backendOperation(
		postCourseConfigurations({
			client: createBackendClient(ctx),
			body
		})
	);
	if (!data) {
		const failure = backendFailure(error, response);
		return { ok: false as const, error: failure.detail ?? failure.code, failure };
	}
	return {
		ok: true as const,
		settings: validateBackendData(response, () => parseCourseConfiguration(data))
	};
}

export async function refreshCourseTemplates(ctx: FetchContext, courseId: number) {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdSettingsTemplatesRefresh({
			client: createBackendClient(ctx),
			path: { courseId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseRefreshJobSchema, data));
}
