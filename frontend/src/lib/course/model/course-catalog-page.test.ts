import { describe, expect, it } from 'vitest';
import { canCreateCourse, mergeCatalogCourses, mergeCatalogEntries } from './course-catalog-page';

describe('course catalog continuation', () => {
	it('enriches a public course when its authenticated page arrives later', () => {
		expect(
			mergeCatalogCourses(
				[{ id: 1, slug: 'course', name: 'Course', role: null, available: null }],
				[{ id: 1, slug: 'course', name: 'Course', role: 'STUDENT', available: true }]
			)
		).toEqual([{ id: 1, slug: 'course', name: 'Course', role: 'STUDENT', available: true }]);
	});

	it('deduplicates configuration discovery pages by stable course id', () => {
		expect(
			mergeCatalogEntries(
				[{ id: 1, name: 'Old' }],
				[
					{ id: 1, name: 'Updated' },
					{ id: 2, name: 'New' }
				]
			)
		).toEqual([
			{ id: 1, name: 'Updated' },
			{ id: 2, name: 'New' }
		]);
	});

	it('keeps course creation available while later discovery pages remain', () => {
		expect(canCreateCourse(true, [], 'next-discovery-page')).toBe(true);
		expect(canCreateCourse(true, [], null)).toBe(false);
		expect(canCreateCourse(false, [], 'next-discovery-page')).toBe(false);
	});
});
