import type { CourseConfigurationDiscovery } from '../course-configuration-models';
import type { FrontCourse } from './course';

export type CourseCatalogCursors = {
	public: string | null;
	owned: string | null;
	discovery: string | null;
};

export type ConfiguredCourseSource = {
	id: number;
	name: string;
	slug: string;
};

export type CourseCatalogChunk = {
	courses: FrontCourse[];
	discovery: CourseConfigurationDiscovery[];
	configuredCourses: ConfiguredCourseSource[];
	cursors: CourseCatalogCursors;
	signedIn: boolean;
};

export function canCreateCourse(
	signedIn: boolean,
	discovery: CourseConfigurationDiscovery[],
	discoveryCursor: string | null
): boolean {
	return signedIn && (discovery.some((course) => !course.configured) || discoveryCursor !== null);
}

export function mergeCatalogCourses(
	current: FrontCourse[],
	incoming: FrontCourse[]
): FrontCourse[] {
	const byId = new Map(current.map((course) => [course.id, course]));
	for (const course of incoming) {
		const previous = byId.get(course.id);
		byId.set(
			course.id,
			previous
				? {
						...previous,
						...course,
						role: course.role ?? previous.role,
						available: course.available ?? previous.available
					}
				: course
		);
	}
	return [...byId.values()];
}

export function mergeCatalogEntries<T extends { id: number }>(current: T[], incoming: T[]): T[] {
	const byId = new Map(current.map((entry) => [entry.id, entry]));
	for (const entry of incoming) byId.set(entry.id, entry);
	return [...byId.values()];
}
