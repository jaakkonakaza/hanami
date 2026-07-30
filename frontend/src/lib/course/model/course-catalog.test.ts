import { describe, expect, it } from 'vitest';
import { courseCatalogHref, orderedCourses } from './course-catalog';
import type { FrontCourse } from './course';

const course = (overrides: Partial<FrontCourse>): FrontCourse => ({
	id: 1,
	slug: 'course',
	name: 'Course',
	role: 'STUDENT',
	available: true,
	...overrides
});

describe('course catalog projection', () => {
	it('orders courses by access level and then by name without mutating the source', () => {
		const source = [
			course({ id: 1, name: 'Student', role: 'STUDENT' }),
			course({ id: 2, name: 'Zeta', role: 'TEACHER' }),
			course({ id: 3, name: 'Alpha', role: 'TEACHER' }),
			course({ id: 4, name: 'Assistant', role: 'ASSISTANT' })
		];

		expect(orderedCourses(source).map(({ id }) => id)).toEqual([3, 2, 4, 1]);
		expect(source.map(({ id }) => id)).toEqual([1, 2, 3, 4]);
	});

	it('keeps public sign-in links separate from inaccessible signed-in courses', () => {
		expect(courseCatalogHref(course({ slug: 'one' }), false)).toBe('/signin?course=one');
		expect(courseCatalogHref(course({ role: null }), true)).toBeNull();
		expect(courseCatalogHref(course({ available: false }), true)).toBeNull();
		expect(courseCatalogHref(course({ slug: 'one' }), true)).toBe('/one/feedbacks');
	});
});
