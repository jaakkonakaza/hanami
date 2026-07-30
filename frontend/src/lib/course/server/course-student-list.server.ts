import { coursePreferenceScope, type UserPreferences } from '$lib/settings/preferences';
import type { Course } from '$lib/course/model/course';
import type { FetchContext } from '$lib/server/backend';
import { getCourseStaff } from '$lib/course/course.server';
import { getCourseUserTags, searchCourseStudents } from './course-students.server';
import type { CourseStudentList } from '$lib/course/model/student';

export async function loadCourseStudents(
	ctx: FetchContext,
	course: Course,
	userId: number | undefined,
	preferences: UserPreferences,
	requestedTags?: string[],
	limit = 50
): Promise<CourseStudentList> {
	const [staffMembers, userTags] = await Promise.all([
		getCourseStaff(ctx, course.id),
		getCourseUserTags(ctx, course.id)
	]);
	const filters = {
		languages: [...new Set(staffMembers.flatMap((member) => member.languages))].sort(),
		tags: [...new Set(staffMembers.flatMap((member) => member.feedbackTags))].sort()
	};

	const own = staffMembers.find((member) => member.userId === userId);
	const defaultTag = own?.feedbackTags[0] ?? own?.languages[0] ?? null;
	const knownTags = new Set(userTags.map((tag) => tag.slug));
	const normalizeTags = (tags: unknown): string[] | undefined => {
		if (!Array.isArray(tags) || !tags.every((tag) => typeof tag === 'string')) return undefined;
		return [...new Set(tags.map((tag) => tag.trim()).filter((tag) => knownTags.has(tag)))];
	};
	const storedTags = normalizeTags(
		preferences.filters[coursePreferenceScope('feedbacks', course.id)]?.tags
	);
	const activeTags = normalizeTags(requestedTags) ?? storedTags ?? (defaultTag ? [defaultTag] : []);
	const result = await searchCourseStudents(ctx, course.id, {
		q: '',
		limit,
		...(activeTags.length ? { tags: activeTags } : {})
	});

	return {
		students: result.students,
		total: result.total,
		filters,
		activeTags,
		defaultTag,
		userTags,
		fetchedAtMillis: result.fetchedAtMillis,
		freshness: result.freshness,
		refreshing: result.refreshing
	};
}
