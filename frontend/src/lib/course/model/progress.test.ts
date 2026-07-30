import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { createFileTree } from '$lib/submissions/model/file-tree';
import { localizedName } from './localized-name';
import { parseCourseStructure, parseStudentProgress } from './progress';
import { COURSE_STRUCTURE_LIMITS } from '$lib/course/course-structure-limits';

describe('localizedName', () => {
	it('parses A+ language markers', () => {
		expect(localizedName('|en:Week 1|fi:Kierros 1|')).toEqual({
			en: 'Week 1',
			fi: 'Kierros 1'
		});
	});

	it('falls back to the raw name when there are no markers', () => {
		expect(localizedName('Hello Scala!')).toEqual({
			en: 'Hello Scala!',
			fi: 'Hello Scala!'
		});
	});

	it('fills a missing language from the other one', () => {
		expect(localizedName('|en:Only English|')).toEqual({
			en: 'Only English',
			fi: 'Only English'
		});
		expect(localizedName('|fi:Vain suomeksi|')).toEqual({
			en: 'Vain suomeksi',
			fi: 'Vain suomeksi'
		});
	});
});

const contractFixture = (name: string) =>
	JSON.parse(
		readFileSync(new URL('../../../../../test-fixtures/contracts/' + name, import.meta.url), 'utf8')
	);

const snapshotJson = contractFixture('course-snapshot.json');

describe('parseCourseStructure', () => {
	it('builds weeks with localized names and file fields', () => {
		const weeks = parseCourseStructure(snapshotJson);
		const week = weeks.find(({ rawName }) => rawName === '|en:Week 1|fi:Kierros 1|')!;
		expect(week.name.fi).toBe('Kierros 1');
		expect(week.assignments).toHaveLength(1);
		expect(week.assignments[0].submittableFileNames).toEqual(['hello.py']);
		expect(week.modules).toEqual(['HelloModule']);
	});

	it('skips weeks that have no assignment entry', () => {
		const weeks = parseCourseStructure(snapshotJson);
		expect(weeks).toHaveLength(1);
	});

	it('fills empty version defaults for the structure-only snapshot', () => {
		const weeks = parseCourseStructure(snapshotJson);
		const week = weeks.find(({ rawName }) => rawName === '|en:Week 1|fi:Kierros 1|')!;
		expect(week.moduleFiles).toEqual({});
		expect(week.assignments[0].submissionsWithPoints).toEqual([]);
		expect(week.assignments[0].bestSubmissionId).toBeNull();
	});

	it('accepts the week boundary and rejects one additional week', () => {
		const week = { id: 1, name: 'Week', modules: [] };
		const atLimit = {
			...snapshotJson,
			weeks: Array.from({ length: COURSE_STRUCTURE_LIMITS.weeks }, (_, index) => ({
				...week,
				id: index + 1
			}))
		};

		expect(() => parseCourseStructure(atLimit)).not.toThrow();
		expect(() =>
			parseCourseStructure({
				...atLimit,
				weeks: [...atLimit.weeks, { ...week, id: COURSE_STRUCTURE_LIMITS.weeks + 1 }]
			})
		).toThrow();
	});

	it('rejects duplicate exercise ids and unsafe file paths before projection', () => {
		const assignment = snapshotJson.weeks[0].modules[0].assignments[0];
		const duplicate = {
			...snapshotJson,
			weeks: [
				{
					...snapshotJson.weeks[0],
					modules: [
						...snapshotJson.weeks[0].modules,
						{ name: 'Other module', assignments: [{ ...assignment }] }
					]
				}
			]
		};
		const unsafePath = structuredClone(snapshotJson);
		unsafePath.weeks[0].modules[0].assignments[0].fileFields[0].filename = '../secret.py';

		expect(() => parseCourseStructure(duplicate)).toThrow();
		expect(() => parseCourseStructure(unsafePath)).toThrow();
	});

	it('rejects more than the globally supported exercise count', () => {
		const assignment = snapshotJson.weeks[0].modules[0].assignments[0];
		const atLimit = {
			...snapshotJson,
			weeks: [
				{
					...snapshotJson.weeks[0],
					modules: [
						{
							name: 'Module',
							assignments: Array.from(
								{ length: COURSE_STRUCTURE_LIMITS.exercises },
								(_, index) => ({ ...assignment, id: index + 1, fileFields: [] })
							)
						}
					]
				}
			]
		};

		expect(() => parseCourseStructure(atLimit)).not.toThrow();
		expect(() =>
			parseCourseStructure({
				...atLimit,
				weeks: [
					{
						...atLimit.weeks[0],
						modules: [
							{
								...atLimit.weeks[0].modules[0],
								assignments: [
									...atLimit.weeks[0].modules[0].assignments,
									{ ...assignment, id: COURSE_STRUCTURE_LIMITS.exercises + 1, fileFields: [] }
								]
							}
						]
					}
				]
			})
		).toThrow();
	});
});

const bestSnapshot = contractFixture('student-progress.json');

describe('parseStudentProgress', () => {
	it('keeps only modules with submitted files', () => {
		const weeks = parseStudentProgress(bestSnapshot);
		expect(weeks).toHaveLength(1);
		expect(weeks[0].modules).toEqual(['HelloModule']);
		expect(weeks[0].points).toBe(8);
		expect(weeks[0].assignments[0].submissionCount).toBe(2);
	});

	it('threads the version pipeline through to the client', () => {
		const weeks = parseStudentProgress(bestSnapshot);
		const assignment = weeks[0].assignments[0];
		expect(assignment.submissionsWithPoints).toEqual([
			{
				id: 5001,
				submissionTime: '2025-07-23T10:14:03Z',
				grade: 8
			},
			{
				id: 5000,
				submissionTime: '2025-07-21T17:14:03Z',
				grade: 5
			}
		]);
		expect(assignment.bestSubmissionId).toBe(5001);
		expect(weeks[0].moduleFiles).toEqual({
			HelloModule: [{ filename: 'hello.py', exerciseId: 100, submissionId: 5001 }]
		});
	});

	it('rejects unsafe integer identifiers while accepting the Unix epoch', () => {
		expect(() => parseStudentProgress({ ...bestSnapshot, fetchedAtMillis: 0 })).not.toThrow();
		expect(() =>
			parseStudentProgress({ ...bestSnapshot, courseId: Number.MAX_SAFE_INTEGER + 1 })
		).toThrow();
	});

	it('rejects duplicate submission ids and inconsistent module-file references', () => {
		const duplicateSubmission = structuredClone(bestSnapshot);
		duplicateSubmission.weeks[0].modules[0].assignments[0].submissions[1].id =
			duplicateSubmission.weeks[0].modules[0].assignments[0].submissions[0].id;
		const inconsistentFile = structuredClone(bestSnapshot);
		inconsistentFile.weeks[0].modules[0].files[0].latestBestSubmissionId = 4999;

		expect(() => parseStudentProgress(duplicateSubmission)).toThrow();
		expect(() => parseStudentProgress(inconsistentFile)).toThrow();
	});

	it('rejects a best submission that is absent from its assignment', () => {
		const danglingBest = structuredClone(bestSnapshot);
		danglingBest.weeks[0].modules[0].assignments[0].bestSubmissionId = 4999;
		danglingBest.weeks[0].modules[0].files[0].latestBestSubmissionId = 4999;

		expect(() => parseStudentProgress(danglingBest)).toThrow();
	});

	it('bounds module files across the complete snapshot', () => {
		const sourceModule = bestSnapshot.weeks[0].modules[0];
		const modules = Array.from({ length: 20 }, (_, moduleIndex) => {
			const exerciseId = moduleIndex + 1;
			const submissionId = moduleIndex + 1;
			const fileFields = Array.from({ length: 501 }, (_, fileIndex) => ({
				key: `file-${fileIndex}`,
				filename: `module-${moduleIndex}/file-${fileIndex}.py`
			}));
			return {
				...sourceModule,
				name: `Module ${moduleIndex}`,
				assignments: [
					{
						...sourceModule.assignments[0],
						id: exerciseId,
						fileFields,
						bestSubmissionId: submissionId,
						submissions: [
							{
								...sourceModule.assignments[0].submissions[0],
								id: submissionId
							}
						]
					}
				],
				files: fileFields.map(({ filename }) => ({
					filename,
					latestBestSubmissionExerciseId: exerciseId,
					latestBestSubmissionId: submissionId
				}))
			};
		});
		const excessiveFiles = structuredClone(bestSnapshot);
		excessiveFiles.weeks[0].modules = modules;

		expect(() => parseStudentProgress(excessiveFiles)).toThrow();
	});

	it('bounds per-exercise submissions and their timestamps', () => {
		const submission = bestSnapshot.weeks[0].modules[0].assignments[0].submissions[0];
		const atLimit = structuredClone(bestSnapshot);
		atLimit.weeks[0].modules[0].assignments[0].submissions = Array.from(
			{ length: COURSE_STRUCTURE_LIMITS.submissionsPerExercise },
			(_, index) => ({ ...submission, id: index + 1 })
		);
		atLimit.weeks[0].modules[0].assignments[0].bestSubmissionId = 1;
		atLimit.weeks[0].modules[0].files[0].latestBestSubmissionId = 1;
		const overLimit = structuredClone(atLimit);
		overLimit.weeks[0].modules[0].assignments[0].submissions.push({
			...submission,
			id: COURSE_STRUCTURE_LIMITS.submissionsPerExercise + 1
		});
		const longTimestamp = structuredClone(bestSnapshot);
		longTimestamp.weeks[0].modules[0].assignments[0].submissions[0].submittedAt = 'x'.repeat(
			COURSE_STRUCTURE_LIMITS.submissionTimestampChars + 1
		);

		expect(() => parseStudentProgress(atLimit)).not.toThrow();
		expect(() => parseStudentProgress(overLimit)).toThrow();
		expect(() => parseStudentProgress(longTimestamp)).toThrow();
	});
});

describe('createFileTree', () => {
	const weeks = parseStudentProgress(bestSnapshot);

	it('nests week, module and file with points', () => {
		const tree = createFileTree(weeks, true, { view: 'module' });
		expect(tree).toHaveLength(1);
		expect(tree[0].title).toBe('Kierros 1');
		expect(tree[0].children?.[0].title).toBe('HelloModule');
		expect(tree[0].children?.[0].children?.[0].title).toBe('hello.py');
		expect(tree[0].children?.[0].children?.[0].points).toBe(8);
	});

	it('disables weeks without points once student data is loaded', () => {
		const zeroWeeks = weeks.map((w) => ({
			...w,
			assignments: w.assignments.map((a) => ({ ...a, points: 0 }))
		}));
		const tree = createFileTree(zeroWeeks, true, { view: 'module' });
		expect(tree[0].disabled).toBe(true);
	});

	it('stamps kind, locator and versionCount', () => {
		const tree = createFileTree(weeks, true, { view: 'module' });
		expect(tree[0].kind).toBe('week');
		const module = tree[0].children?.[0];
		expect(module?.kind).toBe('module');
		const file = module?.children?.[0];
		expect(file?.kind).toBe('file');
		expect(file?.locator).toEqual({
			weekId: 10,
			module: 'HelloModule',
			filename: 'hello.py'
		});
		expect(file?.versionCount).toBe(2);
	});

	it('picks file points from the latest-best assignment over first-match', () => {
		const week = weeks[0];
		const shared = {
			name: { en: 'Hello (better)', fi: 'Hello (parempi)' },
			moduleName: 'HelloModule',
			submittableFileNames: ['hello.py'],
			submissionCount: 1
		};
		const twoAssignmentWeeks = [
			{
				...week,
				assignments: [
					...week.assignments,
					{
						...shared,
						id: 102,
						points: 10,
						maxPoints: 10,
						submissionsWithPoints: [
							{
								id: 6001,
								url: 'https://plus.example/api/v2/submissions/6001/',
								submissionTime: '2025-07-24T09:00:00Z',
								grade: 10
							}
						],
						bestSubmissionId: 6001
					}
				],
				moduleFiles: {
					HelloModule: [{ filename: 'hello.py', exerciseId: 102, submissionId: 6001 }]
				}
			}
		];
		const tree = createFileTree(twoAssignmentWeeks, true, { view: 'module' });
		const file = tree[0].children?.[0].children?.[0];
		expect(file?.points).toBe(10);
		expect(file?.maxPoints).toBe(10);
		expect(file?.versionCount).toBe(3);
	});

	it('falls back to first-match when latest-best resolution is absent', () => {
		const structureWeeks = parseCourseStructure(snapshotJson);
		const tree = createFileTree(structureWeeks, false, { view: 'module' });
		const file = tree[0].children?.[0].children?.[0];
		expect(file?.title).toBe('hello.py');
		expect(file?.points).toBe(0);
		expect(file?.versionCount).toBe(0);
	});

	it('stamps latestSubmissionTime on files, folders and weeks', () => {
		const tree = createFileTree(weeks, true, { view: 'module' });
		const expected = Date.parse('2025-07-23T10:14:03Z');
		const week = tree[0];
		const module = week.children![0];
		const file = module.children![0];
		expect(file.latestSubmissionTime).toBe(expected);
		expect(module.latestSubmissionTime).toBe(expected);
		expect(week.latestSubmissionTime).toBe(expected);
	});
});

describe('createFileTree assignment view', () => {
	const sharedFileWeeks = () => {
		const base = parseStudentProgress(bestSnapshot)[0];
		return [
			{
				...base,
				assignments: [
					...base.assignments,
					{
						id: 200,
						name: { en: 'Task A', fi: 'Tehtävä A' },
						moduleName: 'HelloModule',
						submittableFileNames: ['functions.py'],
						points: 3,
						maxPoints: 5,
						submissionCount: 1,
						submissionsWithPoints: [
							{ id: 7001, url: '', submissionTime: '2025-07-25T08:00:00Z', grade: 3 }
						],
						bestSubmissionId: 7001
					},
					{
						id: 201,
						name: { en: 'Task B', fi: 'Tehtävä B' },
						moduleName: 'HelloModule',
						submittableFileNames: ['functions.py'],
						points: 0,
						maxPoints: 5,
						submissionCount: 0,
						submissionsWithPoints: [],
						bestSubmissionId: null
					}
				]
			}
		];
	};

	it('builds week -> assignment -> files with unique, exercise-suffixed ids', () => {
		const tree = createFileTree(sharedFileWeeks(), true, { view: 'assignment' });
		expect(tree).toHaveLength(1);
		const assignments = tree[0].children!;
		expect(assignments.map((item) => item.id)).toEqual([
			'10/HelloModule@e100',
			'10/HelloModule@e200',
			'10/HelloModule@e201'
		]);
		expect(assignments.map((item) => item.title)).toEqual(['Hello', 'Tehtävä A', 'Tehtävä B']);
		expect(assignments[1].children![0].id).toBe('10/HelloModule/functions.py@e200');
		expect(assignments[2].children![0].id).toBe('10/HelloModule/functions.py@e201');
	});

	it('narrows file locators to their assignment with its points', () => {
		const tree = createFileTree(sharedFileWeeks(), true, { view: 'assignment' });
		const taskA = tree[0].children![1];
		const file = taskA.children![0];
		expect(file.locator).toEqual({
			weekId: 10,
			module: 'HelloModule',
			filename: 'functions.py',
			exerciseId: 200
		});
		expect(file.points).toBe(3);
		expect(file.maxPoints).toBe(5);
		expect(file.versionCount).toBe(1);
		expect(file.latestSubmissionTime).toBe(Date.parse('2025-07-25T08:00:00Z'));
	});

	it('disables assignments without submissions once points are loaded', () => {
		const tree = createFileTree(sharedFileWeeks(), true, { view: 'assignment' });
		const taskB = tree[0].children![2];
		expect(taskB.disabled).toBe(true);
		expect(taskB.children![0].disabled).toBe(true);
		expect(taskB.children![0].locator?.exerciseId).toBe(201);
		expect('latestSubmissionTime' in taskB).toBe(false);
	});

	it('drops assignments without submittable files and aggregates the week stamp', () => {
		const weeks = parseStudentProgress(bestSnapshot);
		const tree = createFileTree(weeks, true, { view: 'assignment' });
		expect(tree[0].children!.map((item) => item.id)).toEqual(['10/HelloModule@e100']);
		expect(tree[0].latestSubmissionTime).toBe(Date.parse('2025-07-23T10:14:03Z'));
	});
});
