import type { AplusUserTag } from '$lib/aplus/user-tags';

export const COURSE_CONFIGURATION_SCHEMA_VERSION = 1 as const;
export const COURSE_SETTINGS_CSV_HEADER = 'email;languages;feedbackTags;gradingTags';

export type CourseGrader = {
	userId: number;
	languages: string[];
	feedbackTags: string[];
	gradingTags: string[];
	username?: string;
	fullName?: string | null;
	email?: string | null;
	role?: 'ASSISTANT' | 'TEACHER';
};

export type SuspendedGraderTagClaims = Record<string, Record<number, number>>;

export type CourseTemplateSettings = {
	automaticExtensions: boolean;
	extensions: string[];
	excludedPathSegments: string[];
};

export type TemplateCatalogStatus = {
	source: string | null;
	state: 'UNCONFIGURED' | 'READY' | 'STALE' | 'ERROR';
	discoveredModules: number;
	cachedModules: number;
	failedModules: number;
	lastSuccessfulCheckAt: number | null;
	errorCode: string | null;
	effectiveExtensions: string[];
};

export type GraderTagVisibilityUpdate = {
	graders: CourseGrader[];
	suspendedClaims: SuspendedGraderTagClaims;
};

type CourseConfiguration = {
	schemaVersion: typeof COURSE_CONFIGURATION_SCHEMA_VERSION;
	id: number;
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	courseConfigUrl: string | null;
	templates: CourseTemplateSettings;
	ltiLoginUrl: string | null;
	listed: boolean;
	tags: AplusUserTag[];
	visibleTagSlugs: string[];
	graders: CourseGrader[];
	manualGradingExercises: number[];
};

export type VersionedCourseConfiguration = CourseConfiguration & {
	revision: number;
};

export type CourseConfigurationDiscovery = {
	id: number;
	name: string;
	code: string | null;
	htmlUrl: string | null;
	configured: boolean;
};

export type CourseConfigurationDiscoveryPage = {
	courses: CourseConfigurationDiscovery[];
	nextCursor: string | null;
};

export type ConfiguredGraderView = {
	userId: number;
	username: string;
	fullName: string | null;
	role: 'ASSISTANT' | 'TEACHER';
	languages: string[];
	feedbackTags: string[];
	gradingTags: string[];
};
