import { describe, expect, it, vi } from 'vitest';
import type { FetchContext } from '$lib/server/backend';
import type { Course } from '$lib/course/model/course';
import { loadGradingStudent } from '$lib/grading/server/grading-student.server';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';

const course: Course = {
	id: 1,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'TEACHER',
	available: true
};

describe('loadGradingStudent', () => {
	it('loads submission metadata and files from one content request', async () => {
		const fetch = vi.fn(async (input: string | URL | Request) => {
			const url = String(input);
			if (url.endsWith('/assessments/12')) return Response.json({}, { status: 404 });
			if (url.endsWith('/submissions/501/content')) {
				return Response.json({
					id: 501,
					exerciseId: 100,
					maxPoints: 10,
					status: 'ready',
					grade: 8,
					submittedAt: '2026-07-15T10:00:00Z',
					submitterIds: [12],
					htmlUrl: 'https://plus.example/submissions/501',
					feedbackHtml: '<p>Good</p>',
					tags: ['suspicious', 'needs-review'],
					files: [
						{
							filename: 'hello.py',
							preview: 'INLINE',
							contentBase64: 'cHJpbnQoJ2hlbGxvJyk=',
							downloadUrl: 'https://plus.example/files/hello.py',
							downloadKind: 'FILE',
							previewReason: null,
							unchangedLines: [1],
							matchesTemplate: false
						},
						{
							filename: 'unused.py',
							preview: 'INLINE',
							contentBase64: 'cHJpbnQoJ3VudXNlZCcp',
							downloadUrl: 'https://plus.example/files/unused.py',
							downloadKind: 'FILE',
							previewReason: null,
							unchangedLines: [],
							matchesTemplate: false
						}
					]
				});
			}
			throw new Error(`Unexpected request: ${url}`);
		});
		const ctx: FetchContext = {
			fetch: testFetch(fetch),
			cookies: testCookies('session-id'),
			...testRequestContext()
		};

		const result = await loadGradingStudent(ctx, course, 'https://plus.example', {
			courseId: 1,
			exerciseId: 100,
			studentId: 12,
			submissionId: 501,
			weekId: 1,
			module: 'module',
			filename: 'hello.py'
		});

		expect(result.submission).toEqual({
			grade: 8,
			maxPoints: 10,
			status: 'ready',
			htmlUrl: 'https://plus.example/submissions/501',
			fileCount: 2,
			autoFeedback: '<p>Good</p>',
			submitters: [12],
			submissionTags: ['suspicious', 'needs-review']
		});
		expect(result.initialFiles[0].submissionTags).toEqual(['suspicious', 'needs-review']);
		expect(result.initialFiles).toHaveLength(1);
		expect(result.initialFiles[0].filename).toBe('hello.py');
		expect(fetch).toHaveBeenCalledTimes(2);
		expect(fetch.mock.calls.map(([url]) => String(url))).not.toContainEqual(
			expect.stringMatching(/\/submissions\/501$/)
		);
	});
});
