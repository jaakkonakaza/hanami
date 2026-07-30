import { BackendRequestError, InvalidSessionError, type FetchContext } from '$lib/server/backend';
import { APP_VERSION, DOCS_URL, GITHUB_URL, LICENSE_URL } from '$lib/server/config';
import type { CourseConfigurationDiscoveryPage } from '../course-configuration-models';
import type {
	CourseCatalogChunk,
	CourseCatalogCursors,
	ConfiguredCourseSource
} from '../model/course-catalog-page';
import { mergeCatalogEntries } from '../model/course-catalog-page';
import type { AllCourses, CourseList, FrontCourse } from '../model/course';
import { getCourseConfigurations } from './course-settings.server';
import { getAllCourses, getCourses } from './courses.server';

type CatalogRequest = {
	cursors?: CourseCatalogCursors;
	reset?: boolean;
	search?: string;
	signedIn?: boolean;
};

type PrivatePages = {
	mine: CourseList | null;
	discovery: CourseConfigurationDiscoveryPage | null;
	signedIn: boolean;
};

function requestedCursor(
	cursor: string | null | undefined,
	reset: boolean
): string | undefined | null {
	return reset ? undefined : cursor;
}

async function loadPrivateCourses(
	ctx: FetchContext,
	request: CatalogRequest
): Promise<PrivatePages> {
	const reset = request.reset ?? true;
	const ownedCursor = requestedCursor(request.cursors?.owned, reset);
	const discoveryCursor = requestedCursor(request.cursors?.discovery, reset);
	if (request.signedIn === false || (ownedCursor === null && discoveryCursor === null)) {
		return { mine: null, discovery: null, signedIn: request.signedIn ?? false };
	}
	let mine: CourseList | null = null;
	let discovery: CourseConfigurationDiscoveryPage | null = null;
	try {
		[mine, discovery] = await Promise.all([
			ownedCursor === null
				? Promise.resolve(null)
				: getCourses(ctx, { cursor: ownedCursor, search: request.search }),
			discoveryCursor === null
				? Promise.resolve(null)
				: getCourseConfigurations(ctx, {
						cursor: discoveryCursor,
						search: request.search
					}).catch((error) => {
						if (error instanceof BackendRequestError && error.status === 403) return null;
						throw error;
					})
		]);
	} catch (error) {
		if (!(error instanceof InvalidSessionError)) throw error;
		return { mine: null, discovery: null, signedIn: false };
	}
	return { mine, discovery, signedIn: true };
}

function catalogCourses(all: AllCourses | null, mine: CourseList | null): FrontCourse[] {
	const byId = new Map<number, FrontCourse>();
	for (const course of all?.courses ?? []) {
		byId.set(course.id, {
			id: course.id,
			slug: course.slug,
			name: course.name,
			role: null,
			available: null
		});
	}
	for (const course of mine?.courses ?? []) {
		byId.set(course.id, {
			id: course.id,
			slug: course.slug,
			name: course.name,
			role: course.role,
			available: course.available
		});
	}
	return [...byId.values()];
}

function configuredCourses(mine: CourseList | null): ConfiguredCourseSource[] {
	return (mine?.courses ?? [])
		.filter((course) => course.role === 'TEACHER')
		.map((course) => ({ id: course.id, name: course.name, slug: course.slug }));
}

export async function loadCourseCatalogChunk(
	ctx: FetchContext,
	request: CatalogRequest = {}
): Promise<CourseCatalogChunk & { aplusUrl: string | null }> {
	const reset = request.reset ?? true;
	const publicCursor = requestedCursor(request.cursors?.public, reset);
	const [all, privatePages] = await Promise.all([
		publicCursor === null
			? Promise.resolve(null)
			: getAllCourses(ctx, { cursor: publicCursor, search: request.search }),
		loadPrivateCourses(ctx, request)
	]);
	const { mine, discovery, signedIn } = privatePages;
	return {
		aplusUrl: all?.aplusUrl ?? mine?.aplusUrl ?? null,
		courses: catalogCourses(all, mine),
		discovery: discovery?.courses ?? [],
		configuredCourses: configuredCourses(mine),
		cursors: {
			public: all?.nextCursor ?? null,
			owned: signedIn ? (mine?.nextCursor ?? null) : null,
			discovery: signedIn ? (discovery?.nextCursor ?? null) : null
		},
		signedIn
	};
}

export async function loadCourseCatalog(ctx: FetchContext) {
	const page = await loadCourseCatalogChunk(ctx);
	return {
		...page,
		aplusUrl: page.aplusUrl ?? '',
		site: {
			github: GITHUB_URL,
			docs: DOCS_URL,
			license: LICENSE_URL,
			version: APP_VERSION
		}
	};
}

export async function loadCourseCreationCatalog(ctx: FetchContext) {
	let page = await loadPrivateCourses(ctx, {});
	let discovery = page.discovery?.courses ?? [];
	let sources = configuredCourses(page.mine);
	let cursors: CourseCatalogCursors = {
		public: null,
		owned: page.signedIn ? (page.mine?.nextCursor ?? null) : null,
		discovery: page.signedIn ? (page.discovery?.nextCursor ?? null) : null
	};
	const requestedPages = new Set<string>();

	while (page.signedIn && (cursors.owned !== null || cursors.discovery !== null)) {
		const pageKey = JSON.stringify([cursors.owned, cursors.discovery]);
		if (!requestedPages.add(pageKey)) throw new TypeError('Course catalog cursor did not advance');
		page = await loadPrivateCourses(ctx, { cursors, reset: false, signedIn: true });
		discovery = mergeCatalogEntries(discovery, page.discovery?.courses ?? []);
		sources = mergeCatalogEntries(sources, configuredCourses(page.mine));
		cursors = {
			public: null,
			owned: page.signedIn ? (page.mine?.nextCursor ?? null) : null,
			discovery: page.signedIn ? (page.discovery?.nextCursor ?? null) : null
		};
	}

	return { discovery, configuredCourses: sources, signedIn: page.signedIn };
}
