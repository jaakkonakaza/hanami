import type { FrontCourse } from './course';

export function orderedCourses(courses: FrontCourse[]): FrontCourse[] {
	return [...courses].sort(
		(left, right) => roleRank(left) - roleRank(right) || left.name.localeCompare(right.name)
	);
}

export function courseCatalogHref(course: FrontCourse, signedIn: boolean): string | null {
	if (!signedIn) return `/signin?course=${course.slug}`;
	if (course.role === null || course.available === false) return null;
	return `/${course.slug}/feedbacks`;
}

function roleRank(course: FrontCourse): number {
	if (course.role === 'TEACHER') return 0;
	if (course.role === 'ASSISTANT') return 1;
	if (course.role === 'STUDENT') return 2;
	return 3;
}
