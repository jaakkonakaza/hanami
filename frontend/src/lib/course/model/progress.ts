import * as v from 'valibot';
import { localizedName } from './localized-name';
import { COURSE_STRUCTURE_LIMITS } from '$lib/course/course-structure-limits';
import { LANGUAGE_SLUG } from '$lib/course/course-configuration-validation';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { nonNegativeSafeIntegerSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

type SubmissionWithPoints = {
	id: number;
	submissionTime: string;
	grade: number;
};

type ModuleFileBest = {
	filename: string;
	exerciseId: number | null;
	submissionId: number | null;
};

export type Assignment = {
	id: number;
	name: Record<string, string>;
	moduleName: string;
	submittableFileNames: string[];
	points: number;
	maxPoints: number;
	submissionCount: number;
	submissionsWithPoints: SubmissionWithPoints[];
	bestSubmissionId: number | null;
	maxSubmissions?: number;
};

export type Week = {
	name: Record<string, string>;
	rawName: string;
	id: number;
	modules: string[];
	points: number;
	maxPoints: number;
	assignments: Assignment[];
	moduleFiles: Record<string, ModuleFileBest[]>;
};

function boundedRequiredText(maxChars: number) {
	return v.pipe(
		v.string(),
		v.maxLength(maxChars),
		v.check(
			(value) =>
				value.trim().length > 0 && ![...value].some((character) => /\p{Cc}/u.test(character)),
			'Text must be non-blank and contain no control characters'
		)
	);
}

const languageSchema = v.pipe(v.string(), v.regex(LANGUAGE_SLUG));
const exercisePointsSchema = v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_POINTS));
const aggregatePointsSchema = v.pipe(
	nonNegativeSafeIntegerSchema,
	v.maxValue(COURSE_STRUCTURE_LIMITS.exercises * MAX_GRADING_POINTS)
);
const filenameSchema = v.pipe(
	boundedRequiredText(COURSE_STRUCTURE_LIMITS.filenameChars),
	v.check(
		(filename) =>
			!filename.startsWith('/') &&
			!filename.includes('\\') &&
			!filename.split('/').some((segment) => segment === '' || segment === '.' || segment === '..'),
		'Filename must be a normalized relative path'
	)
);
const fileFieldSchema = v.object({
	key: boundedRequiredText(COURSE_STRUCTURE_LIMITS.fileFieldKeyChars),
	filename: filenameSchema
});
const fileFieldsSchema = v.pipe(
	v.array(fileFieldSchema),
	v.maxLength(COURSE_STRUCTURE_LIMITS.formFieldsPerExercise)
);
const structureAssignmentSchema = v.object({
	id: positiveSafeIntegerSchema,
	name: boundedRequiredText(COURSE_STRUCTURE_LIMITS.exerciseNameChars),
	maxPoints: exercisePointsSchema,
	fileFields: fileFieldsSchema
});
const structureModuleSchema = v.object({
	name: boundedRequiredText(COURSE_STRUCTURE_LIMITS.exerciseNameChars),
	assignments: v.pipe(
		v.array(structureAssignmentSchema),
		v.minLength(1),
		v.maxLength(COURSE_STRUCTURE_LIMITS.exercises)
	)
});
const structureWeekSchema = v.object({
	name: boundedRequiredText(COURSE_STRUCTURE_LIMITS.weekNameChars),
	id: positiveSafeIntegerSchema,
	modules: v.pipe(v.array(structureModuleSchema), v.maxLength(COURSE_STRUCTURE_LIMITS.exercises))
});
const courseSnapshotSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	lang: languageSchema,
	courseConfigName: v.pipe(
		v.string(),
		v.maxLength(COURSE_STRUCTURE_LIMITS.courseConfigNameChars),
		v.check(
			(value) =>
				value === '' ||
				(value.trim().length > 0 && ![...value].some((character) => /\p{Cc}/u.test(character))),
			'Course configuration name is invalid'
		)
	),
	weeks: v.pipe(v.array(structureWeekSchema), v.maxLength(COURSE_STRUCTURE_LIMITS.weeks)),
	fetchedAtMillis: nonNegativeSafeIntegerSchema,
	freshness: v.picklist(['fresh', 'stale']),
	refreshing: v.boolean()
});

const nullablePositiveSafeIntegerSchema = v.nullable(positiveSafeIntegerSchema);
const submissionSchema = v.object({
	id: positiveSafeIntegerSchema,
	submittedAt: boundedRequiredText(COURSE_STRUCTURE_LIMITS.submissionTimestampChars),
	grade: exercisePointsSchema
});
const progressAssignmentSchema = v.object({
	id: positiveSafeIntegerSchema,
	name: boundedRequiredText(COURSE_STRUCTURE_LIMITS.exerciseNameChars),
	fileFields: fileFieldsSchema,
	points: exercisePointsSchema,
	maxPoints: exercisePointsSchema,
	bestSubmissionId: nullablePositiveSafeIntegerSchema,
	submissions: v.pipe(
		v.array(submissionSchema),
		v.maxLength(COURSE_STRUCTURE_LIMITS.submissionsPerExercise)
	)
});
const moduleFileSchema = v.object({
	filename: filenameSchema,
	latestBestSubmissionExerciseId: nullablePositiveSafeIntegerSchema,
	latestBestSubmissionId: nullablePositiveSafeIntegerSchema
});
const progressModuleSchema = v.object({
	name: boundedRequiredText(COURSE_STRUCTURE_LIMITS.exerciseNameChars),
	assignments: v.pipe(
		v.array(progressAssignmentSchema),
		v.minLength(1),
		v.maxLength(COURSE_STRUCTURE_LIMITS.exercises)
	),
	files: v.pipe(v.array(moduleFileSchema), v.maxLength(COURSE_STRUCTURE_LIMITS.fileFields))
});
const progressWeekSchema = v.object({
	name: boundedRequiredText(COURSE_STRUCTURE_LIMITS.weekNameChars),
	id: positiveSafeIntegerSchema,
	points: aggregatePointsSchema,
	maxPoints: aggregatePointsSchema,
	modules: v.pipe(v.array(progressModuleSchema), v.maxLength(COURSE_STRUCTURE_LIMITS.exercises))
});
const positiveSafeIntegerStringSchema = v.pipe(
	v.string(),
	v.regex(/^[1-9]\d*$/),
	v.check(
		(value) => Number.isSafeInteger(Number(value)),
		'Student ID must be a positive safe integer'
	)
);
const studentBestSnapshotSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	lang: languageSchema,
	studentId: positiveSafeIntegerStringSchema,
	weeks: v.pipe(v.array(progressWeekSchema), v.maxLength(COURSE_STRUCTURE_LIMITS.weeks)),
	fetchedAtMillis: nonNegativeSafeIntegerSchema,
	freshness: v.picklist(['fresh', 'stale']),
	refreshing: v.boolean()
});

function hasUniqueValues<T>(values: readonly T[]): boolean {
	return new Set(values).size === values.length;
}

function requireUnique<T>(values: readonly T[], label: string): void {
	if (!hasUniqueValues(values)) throw new TypeError(`${label} must be unique`);
}

function requireValidFileFields(
	fileFields: v.InferOutput<typeof fileFieldsSchema>,
	label: string
): void {
	requireUnique(
		fileFields.map(({ key }) => key),
		`${label} file-field keys`
	);
	requireUnique(
		fileFields.map(({ filename }) => filename),
		`${label} filenames`
	);
}

function validateCourseSnapshot(snapshot: v.InferOutput<typeof courseSnapshotSchema>): void {
	requireUnique(
		snapshot.weeks.map(({ id }) => id),
		'Course week IDs'
	);
	const assignments = snapshot.weeks.flatMap(({ modules }) =>
		modules.flatMap(({ assignments }) => assignments)
	);
	if (assignments.length > COURSE_STRUCTURE_LIMITS.exercises) {
		throw new TypeError('Course snapshot has too many exercises');
	}
	requireUnique(
		assignments.map(({ id }) => id),
		'Course exercise IDs'
	);
	let fileFieldCount = 0;
	for (const week of snapshot.weeks) {
		requireUnique(
			week.modules.map(({ name }) => name),
			`Week ${week.id} module names`
		);
		for (const module of week.modules) {
			for (const assignment of module.assignments) {
				requireValidFileFields(assignment.fileFields, `Exercise ${assignment.id}`);
				fileFieldCount += assignment.fileFields.length;
			}
		}
	}
	if (fileFieldCount > COURSE_STRUCTURE_LIMITS.fileFields) {
		throw new TypeError('Course snapshot has too many file fields');
	}
}

function validateStudentSnapshot(snapshot: v.InferOutput<typeof studentBestSnapshotSchema>): void {
	requireUnique(
		snapshot.weeks.map(({ id }) => id),
		'Progress week IDs'
	);
	const assignments = snapshot.weeks.flatMap(({ modules }) =>
		modules.flatMap(({ assignments }) => assignments)
	);
	if (assignments.length > COURSE_STRUCTURE_LIMITS.exercises) {
		throw new TypeError('Student progress has too many exercises');
	}
	requireUnique(
		assignments.map(({ id }) => id),
		'Progress exercise IDs'
	);
	const submissions = assignments.flatMap(({ submissions }) => submissions);
	if (submissions.length > COURSE_STRUCTURE_LIMITS.submissions) {
		throw new TypeError('Student progress has too many submissions');
	}
	requireUnique(
		submissions.map(({ id }) => id),
		'Progress submission IDs'
	);

	let fileFieldCount = 0;
	let moduleFileCount = 0;
	for (const week of snapshot.weeks) {
		requireUnique(
			week.modules.map(({ name }) => name),
			`Progress week ${week.id} module names`
		);
		for (const module of week.modules) {
			moduleFileCount += module.files.length;
			requireUnique(
				module.files.map(({ filename }) => filename),
				`Progress module ${module.name} filenames`
			);
			for (const assignment of module.assignments) {
				requireValidFileFields(assignment.fileFields, `Progress exercise ${assignment.id}`);
				fileFieldCount += assignment.fileFields.length;
				if (
					assignment.bestSubmissionId !== null &&
					!assignment.submissions.some(({ id }) => id === assignment.bestSubmissionId)
				) {
					throw new TypeError('Progress exercise best submission is missing');
				}
			}
			const assignmentsById = new Map(
				module.assignments.map((assignment) => [assignment.id, assignment])
			);
			const knownFilenames = new Set(
				module.assignments.flatMap(({ fileFields }) => fileFields.map(({ filename }) => filename))
			);
			for (const file of module.files) {
				if (!knownFilenames.has(file.filename)) {
					throw new TypeError('Progress module file is not declared by an assignment');
				}
				const exerciseId = file.latestBestSubmissionExerciseId;
				const submissionId = file.latestBestSubmissionId;
				if ((exerciseId === null) !== (submissionId === null)) {
					throw new TypeError('Progress module file has incomplete latest-submission metadata');
				}
				if (exerciseId !== null) {
					const assignment = assignmentsById.get(exerciseId);
					if (
						assignment === undefined ||
						assignment.bestSubmissionId !== submissionId ||
						!assignment.fileFields.some(({ filename }) => filename === file.filename)
					) {
						throw new TypeError('Progress module file points to another assignment');
					}
				}
			}
		}
	}
	if (moduleFileCount > COURSE_STRUCTURE_LIMITS.fileFields) {
		throw new TypeError('Student progress has too many module files');
	}
	if (fileFieldCount > COURSE_STRUCTURE_LIMITS.fileFields) {
		throw new TypeError('Student progress has too many file fields');
	}
}

export function parseCourseStructure(value: unknown): Week[] {
	const snapshot = v.parse(courseSnapshotSchema, value);
	validateCourseSnapshot(snapshot);
	return snapshot.weeks
		.filter((week) => week.modules.some((module) => module.assignments.length > 0))
		.map((week) => ({
			id: week.id,
			points: 0,
			maxPoints: 0,
			name: localizedName(week.name),
			rawName: week.name,
			modules: week.modules.map((module) => module.name),
			assignments: week.modules.flatMap((module) =>
				module.assignments.map((assignment) => ({
					id: assignment.id,
					name: localizedName(assignment.name),
					moduleName: module.name,
					submittableFileNames: assignment.fileFields.map(({ filename }) => filename),
					points: 0,
					maxPoints: 0,
					submissionCount: 0,
					submissionsWithPoints: [],
					bestSubmissionId: null
				}))
			),
			moduleFiles: {}
		}));
}

export function parseStudentProgress(value: unknown): Week[] {
	const snapshot = v.parse(studentBestSnapshotSchema, value);
	validateStudentSnapshot(snapshot);
	return snapshot.weeks.map((week) => {
		const modules = week.modules.filter((module) =>
			module.assignments.some(
				(assignment) => assignment.fileFields.length > 0 && assignment.submissions.length > 0
			)
		);
		return {
			name: localizedName(week.name),
			rawName: week.name,
			id: week.id,
			points: week.points,
			maxPoints: week.maxPoints,
			modules: modules.map((module) => module.name),
			assignments: modules.flatMap((module) =>
				module.assignments.map((assignment) => ({
					id: assignment.id,
					name: localizedName(assignment.name),
					moduleName: module.name,
					submittableFileNames: assignment.fileFields.map(({ filename }) => filename),
					points: assignment.points,
					maxPoints: assignment.maxPoints,
					submissionCount: assignment.submissions.length,
					submissionsWithPoints: assignment.submissions.map((submission) => ({
						id: submission.id,
						submissionTime: submission.submittedAt,
						grade: submission.grade
					})),
					bestSubmissionId: assignment.bestSubmissionId
				}))
			),
			moduleFiles: Object.fromEntries(
				modules.map((module) => [
					module.name,
					module.files.map((file) => ({
						filename: file.filename,
						exerciseId: file.latestBestSubmissionExerciseId,
						submissionId: file.latestBestSubmissionId
					}))
				])
			)
		};
	});
}
