import type { AplusUserTag } from '$lib/aplus/user-tags';
import type * as v from 'valibot';
import { courseStudentSchema } from './student-schema';

export type CourseStudent = v.InferOutput<typeof courseStudentSchema>;

export type CourseStudentList = {
	students: CourseStudent[];
	total: number;
	filters: { languages: string[]; tags: string[] };
	activeTags: string[];
	defaultTag: string | null;
	userTags: AplusUserTag[];
	fetchedAtMillis: number;
	freshness: 'fresh' | 'stale';
	refreshing: boolean;
};

export type CourseStudentPoints = {
	points: number;
	maxPoints: number;
	difficulties: { difficulty: string; points: number; maxPoints: number }[];
};

export const EMPTY_COURSE_STUDENT_LIST: CourseStudentList = {
	students: [],
	total: 0,
	filters: { languages: [], tags: [] },
	activeTags: [],
	defaultTag: null,
	userTags: [],
	fetchedAtMillis: 0,
	freshness: 'fresh',
	refreshing: false
};
