import { newAnnotation, type Annotation } from '$lib/annotations/annotations';
import type { Document } from '$lib/documents/schema';
import type { LineData } from '$lib/files/highlight-model';
import type { Week } from '$lib/course/model/progress';
import { fileKey } from '$lib/submissions/model/file-ref';
import type { LoadedFile, LoadFilesInput } from './review-files';

// Shared fixtures for the review-state and history test suites: one week with
// two assignments, hello.py having two submissions and util/extra sharing one.

export const helloBase = '1/exercise1/hello.py';
export const helloBest = '1/exercise1/hello.py@101:5002';
export const helloOld = '1/exercise1/hello.py@101:5001';
export const utilBase = '1/exercise2/util.py';
export const utilBest = '1/exercise2/util.py@102:6001';
export const extraBase = '1/exercise2/extra.py';
export const extraBest = '1/exercise2/extra.py@102:6001';

export const week = (): Week => ({
	name: { en: 'Week 1', fi: 'Kierros 1' },
	rawName: '|en:Week 1|fi:Kierros 1|',
	id: 1,
	modules: ['exercise1', 'exercise2'],
	points: 12,
	maxPoints: 20,
	assignments: [
		{
			id: 101,
			name: { en: 'Hello', fi: 'Hei' },
			moduleName: 'exercise1',
			submittableFileNames: ['hello.py'],
			points: 8,
			maxPoints: 10,
			submissionCount: 2,
			submissionsWithPoints: [
				{ id: 5001, submissionTime: '2025-07-21T17:14:03Z', grade: 5 },
				{ id: 5002, submissionTime: '2025-07-22T10:00:00Z', grade: 8 }
			],
			bestSubmissionId: 5002
		},
		{
			id: 102,
			name: { en: 'Util', fi: 'Apuri' },
			moduleName: 'exercise2',
			submittableFileNames: ['util.py', 'extra.py'],
			points: 4,
			maxPoints: 10,
			submissionCount: 1,
			submissionsWithPoints: [{ id: 6001, submissionTime: '2025-07-20T08:00:00Z', grade: 4 }],
			bestSubmissionId: 6001
		}
	],
	moduleFiles: {
		exercise1: [{ filename: 'hello.py', exerciseId: 101, submissionId: 5002 }],
		exercise2: [
			{ filename: 'util.py', exerciseId: 102, submissionId: 6001 },
			{ filename: 'extra.py', exerciseId: 102, submissionId: 6001 }
		]
	}
});

const filesBySubmission: Record<string, string[]> = {
	'101:5001': ['hello.py'],
	'101:5002': ['hello.py'],
	'102:6001': ['util.py', 'extra.py']
};

const lineData = (text: string): LineData => ({
	paletteId: 'test',
	palette: [],
	lines: [{ line: 1, isTemplate: false, tokens: [{ text, style: 0 }] }]
});

type LoadedFilesFixtureInput = Omit<LoadFilesInput, 'filenames'> & {
	filenames?: readonly string[];
};

export const loadedFilesFor = (input: LoadedFilesFixtureInput): LoadedFile[] =>
	(filesBySubmission[`${input.exerciseId}:${input.submissionId}`] ?? [])
		.filter((filename) => input.filenames === undefined || input.filenames.includes(filename))
		.map((filename) => {
			const ref = {
				weekId: input.weekId,
				module: input.module,
				filename,
				exerciseId: input.exerciseId,
				submissionId: input.submissionId
			};
			return {
				kind: 'code',
				key: fileKey(ref),
				ref,
				filename,
				submissionTime:
					input.submissionId === 5001 ? '2025-07-21T17:14:03Z' : '2025-07-22T10:00:00Z',
				grade: input.submissionId === 5001 ? 5 : 8,
				maxPoints: 10,
				submissionHtmlUrl: 'https://aplus.example/ex1',
				submissionTags: [],
				code: lineData(`code of ${filename}@${input.submissionId}`),
				unchangedLines: [],
				matchesTemplate: false
			};
		});

export const ann = (
	html: string,
	extra: { id?: string; staffOnly?: boolean; categoryId?: string; phraseId?: string } = {}
): Annotation =>
	newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 5 },
		{ contentHtml: html, ...extra }
	);

export const doc = (over: Partial<Document> = {}): Document => ({
	studentId: '123',
	title: 'Feedback',
	blocks: [],
	fileAnnotations: {},
	...over
});

export function deferred<T>() {
	let resolve!: (value: T) => void;
	let reject!: (reason?: unknown) => void;
	const promise = new Promise<T>((res, rej) => {
		resolve = res;
		reject = rej;
	});
	return { promise, resolve, reject };
}
