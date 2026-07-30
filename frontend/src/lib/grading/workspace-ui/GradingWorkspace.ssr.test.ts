import { describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import { loadedFilesFor, week } from '$lib/review/test-fixtures';
import GradingWorkspaceSsrHarness from './GradingWorkspaceSsrHarness.svelte';

describe('GradingWorkspace SSR', () => {
	it('renders the preloaded file with its code and queue tags without the loading state', () => {
		const initialFiles = loadedFilesFor({
			courseId: 1,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		});
		const { body } = render(GradingWorkspaceSsrHarness, {
			props: {
				courseId: 1,
				exerciseId: 101,
				lang: 'en',
				rubricLang: 'en',
				rubricLanguages: ['en'],
				rubric: { title: 'Hello rubric', type: 'points', aggregation: 'sum', categories: [] },
				scope: {
					weekId: 1,
					module: 'exercise1',
					submittableFileNames: ['hello.py']
				},
				weeks: [week()],
				entry: {
					studentId: 42,
					submissionId: 5002,
					submissionTime: '2025-07-22T10:00:00Z',
					autoGrade: 8,
					submissionTags: ['suspicious'],
					languageTags: ['en'],
					claimedTagSlugs: [],
					assessmentStatus: null,
					assessmentPoints: null,
					graderUserId: null,
					members: [
						{
							id: 42,
							fullName: 'Test Student'
						}
					],
					assigneeUserId: null,
					gradingMode: 'AUTOMATIC'
				},
				initialStudent: {
					studentId: 42,
					submissionId: 5002,
					status: 'ready',
					data: {
						assessment: null,
						submission: {
							grade: 8,
							maxPoints: 10,
							status: 'ready',
							htmlUrl: 'https://plus.example.test/submissions/5002',
							fileCount: 1,
							autoFeedback: '<p>Automated feedback</p>',
							submitters: [42],
							submissionTags: []
						},
						lockedByOtherGrader: false
					},
					initialFiles
				},
				entryIndex: 0,
				isTeacher: true,
				initialStepRaw: null,
				layout: { columnLeftPercent: 20, filesPercent: 35, asideWidth: 400 },
				onEntryUpdate: vi.fn()
			}
		});

		expect(body).toContain('id="1/exercise1/hello.py@101:5002"');
		expect(body).toContain('code of hello.py@5002');
		expect(body).toContain('suspicious');
		expect(body).not.toContain('Download submission ZIP');
		expect(body).not.toContain('Open in A+');
		expect(body).not.toContain('https://aplus.example/ex1');
		expect(body).not.toContain('Points 8 of 10');
		expect(body).toContain('sandbox="allow-popups allow-popups-to-escape-sandbox"');
		expect(body).not.toContain('aria-label="Loading code"');
		expect(body).not.toContain('graded manually in Hanami');
		expect(body).not.toContain('Hide files matching the template');
	});

	it('hides archive download when a submission exceeds the archive file limit', () => {
		const { body } = render(GradingWorkspaceSsrHarness, {
			props: {
				courseId: 1,
				exerciseId: 101,
				lang: 'en',
				rubricLang: 'en',
				rubricLanguages: ['en'],
				rubric: { title: 'Hello rubric', type: 'points', aggregation: 'sum', categories: [] },
				scope: {
					weekId: 1,
					module: 'exercise1',
					submittableFileNames: ['hello.py']
				},
				weeks: [week()],
				entry: {
					studentId: 42,
					submissionId: 5002,
					submissionTime: '2025-07-22T10:00:00Z',
					autoGrade: 8,
					submissionTags: [],
					languageTags: [],
					claimedTagSlugs: [],
					assessmentStatus: null,
					assessmentPoints: null,
					graderUserId: null,
					members: [],
					assigneeUserId: null,
					gradingMode: 'AUTOMATIC'
				},
				initialStudent: {
					studentId: 42,
					submissionId: 5002,
					status: 'ready',
					data: {
						assessment: null,
						submission: {
							grade: 8,
							maxPoints: 10,
							status: 'ready',
							htmlUrl: 'https://plus.example.test/submissions/5002',
							fileCount: 501,
							autoFeedback: '',
							submitters: [42],
							submissionTags: []
						},
						lockedByOtherGrader: false
					},
					initialFiles: []
				},
				entryIndex: 0,
				isTeacher: true,
				initialStepRaw: null,
				layout: { columnLeftPercent: 20, filesPercent: 35, asideWidth: 400 },
				onEntryUpdate: vi.fn()
			}
		});

		expect(body).not.toContain('Download submission ZIP');
	});

	it('renders the code of a preloaded template-matching file during SSR', () => {
		const initialFiles = loadedFilesFor({
			courseId: 1,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		}).map((file) => ({ ...file, matchesTemplate: true }));
		const { body } = render(GradingWorkspaceSsrHarness, {
			props: {
				courseId: 1,
				exerciseId: 101,
				lang: 'en',
				rubricLang: 'en',
				rubricLanguages: ['en'],
				rubric: { title: 'Hello rubric', type: 'points', aggregation: 'sum', categories: [] },
				scope: {
					weekId: 1,
					module: 'exercise1',
					submittableFileNames: ['hello.py']
				},
				weeks: [week()],
				entry: {
					studentId: 42,
					submissionId: 5002,
					submissionTime: '2025-07-22T10:00:00Z',
					autoGrade: 8,
					submissionTags: [],
					languageTags: ['en'],
					claimedTagSlugs: [],
					assessmentStatus: null,
					assessmentPoints: null,
					graderUserId: null,
					members: [{ id: 42, fullName: 'Test Student' }],
					assigneeUserId: null,
					gradingMode: 'AUTOMATIC'
				},
				initialStudent: {
					studentId: 42,
					submissionId: 5002,
					status: 'ready',
					data: {
						assessment: null,
						submission: {
							grade: 8,
							maxPoints: 10,
							status: 'ready',
							htmlUrl: 'https://plus.example.test/submissions/5002',
							fileCount: 1,
							autoFeedback: '',
							submitters: [42],
							submissionTags: []
						},
						lockedByOtherGrader: false
					},
					initialFiles
				},
				entryIndex: 0,
				isTeacher: true,
				initialStepRaw: null,
				layout: { columnLeftPercent: 20, filesPercent: 35, asideWidth: 400 },
				onEntryUpdate: vi.fn()
			}
		});

		expect(body).toContain('id="1/exercise1/hello.py@101:5002"');
		expect(body).toContain('code of hello.py@5002');
	});

	it('keeps manual submission files while suppressing all autograder output', () => {
		const initialFiles = loadedFilesFor({
			courseId: 1,
			weekId: 1,
			module: 'exercise1',
			exerciseId: 101,
			submissionId: 5002
		});
		const { body } = render(GradingWorkspaceSsrHarness, {
			props: {
				courseId: 1,
				exerciseId: 101,
				lang: 'en',
				rubricLang: 'en',
				rubricLanguages: ['en'],
				rubric: { title: 'Manual rubric', type: 'points', aggregation: 'sum', categories: [] },
				scope: {
					weekId: 1,
					module: 'exercise1',
					submittableFileNames: ['hello.py']
				},
				weeks: [week()],
				entry: {
					studentId: 42,
					submissionId: 5002,
					submissionTime: '2025-07-22T10:00:00Z',
					autoGrade: 0,
					submissionTags: [],
					languageTags: ['en'],
					claimedTagSlugs: [],
					assessmentStatus: null,
					assessmentPoints: null,
					graderUserId: null,
					members: [
						{ id: 42, fullName: 'Pair Student' },
						{ id: 43, fullName: 'Pair Partner' }
					],
					assigneeUserId: null,
					gradingMode: 'MANUAL'
				},
				initialStudent: {
					studentId: 42,
					submissionId: 5002,
					status: 'ready',
					data: {
						assessment: null,
						submission: {
							grade: 0,
							maxPoints: 200,
							status: 'waiting',
							htmlUrl: 'https://plus.example.test/submissions/5002',
							fileCount: 1,
							autoFeedback: 'AUTOGRADER_OUTPUT_MUST_NOT_RENDER',
							submitters: [42, 43],
							submissionTags: []
						},
						lockedByOtherGrader: false
					},
					initialFiles
				},
				entryIndex: 0,
				isTeacher: true,
				initialStepRaw: null,
				layout: { columnLeftPercent: 20, filesPercent: 35, asideWidth: 400 },
				onEntryUpdate: vi.fn()
			}
		});

		expect(body).toContain('id="1/exercise1/hello.py@101:5002"');
		expect(body).toContain('code of hello.py@5002');
		expect(body).not.toContain('AUTOGRADER_OUTPUT_MUST_NOT_RENDER');
		expect(body).not.toContain('No submission');
		expect(body).not.toContain('graded manually in Hanami');
	});
});
