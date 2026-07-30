import { beforeEach, describe, expect, it, vi } from 'vitest';
import { EMPTY_COURSE_STUDENT_LIST } from '$lib/course/model/student';
import type { Course } from '$lib/course/model/course';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { testFetchContext } from '$lib/server/test-fixtures';
import { loadExistingReviewPage, loadNewReviewPage } from './review-page.server';

const dependencies = vi.hoisted(() => ({
	requestContext: vi.fn(),
	findDocument: vi.fn(),
	findMyDocument: vi.fn(),
	staffReviewData: vi.fn(),
	preloadDocumentFiles: vi.fn(async () => []),
	loadCourseStudents: vi.fn(async () => EMPTY_COURSE_STUDENT_LIST)
}));

vi.mock(import('$lib/server/backend'), () => ({
	requestContext: dependencies.requestContext
}));

vi.mock(import('$lib/documents/documents.server'), () => ({
	findDocument: dependencies.findDocument,
	findMyDocument: dependencies.findMyDocument
}));

vi.mock(import('$lib/course/course.server'), () => ({
	courseLang: () => 'en',
	loadCourseStudents: dependencies.loadCourseStudents
}));

vi.mock(import('./review-files.server'), () => ({
	REVIEW_FILE_PRELOAD_TIMEOUT_MS: 300 as const,
	preloadDocumentFiles: dependencies.preloadDocumentFiles
}));

vi.mock(import('./review-load.server'), () => ({
	emptyDocument: (studentId: string) => ({
		studentId,
		title: '',
		blocks: [],
		fileAnnotations: {}
	}),
	staffReviewData: dependencies.staffReviewData
}));

const course: Course = {
	id: 7,
	slug: 'test-course',
	name: 'Test Course',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'TEACHER',
	available: true
};

const parent = {
	course,
	me: {
		userId: 1,
		username: 'teacher',
		fullName: 'Test Teacher',
		email: null
	},
	aplusUrl: 'https://aplus.example',
	preferences: EMPTY_USER_PREFERENCES
};

const listedDocument = {
	id: 'ListedDoc001',
	studentId: 13,
	title: 'Earlier feedback',
	commentCount: 3,
	sharedWithStudent: false,
	updatedAtMillis: 1_720_000_000_000
};

beforeEach(() => {
	vi.clearAllMocks();
	dependencies.requestContext.mockReturnValue(testFetchContext(async () => Response.json({})));
	dependencies.staffReviewData.mockImplementation(
		async (_ctx, loadedCourse: Course, studentId: string, documentData) => ({
			course: loadedCourse,
			lang: 'en',
			readOnly: false as const,
			weeksRegion: streamedRegionOf([]),
			studentWeeksRegion: streamedRegionOf([]),
			studentId,
			studentNameRegion: streamedRegionOf<string | null>('Aahil Campbell'),
			documentData,
			documentsRegion: streamedRegionOf({
				items: [listedDocument],
				nextCursor: 'next-page'
			}),
			hideCourseTabs: true
		})
	);
});

describe('review page navbar data', () => {
	it('serializes the complete existing-document state for the root presenter', async () => {
		dependencies.findDocument.mockResolvedValue({
			id: 'CurrentDoc01',
			studentId: 13,
			authorUserId: 1,
			sharedWithStudent: true,
			updatedAtMillis: 1_730_000_000_000,
			document: {
				encoding: 'hanami-markdown',
				studentId: '13',
				title: 'Current feedback',
				sharedWithStudent: true,
				blocks: [],
				fileAnnotations: {}
			}
		});

		const result = await loadExistingReviewPage(parent, 'CurrentDoc01');

		expect(result.kind).toBe('loaded');
		if (result.kind !== 'loaded') return;
		expect(result.data.workspaceNavbar).toEqual({
			kind: 'review',
			studentId: '13',
			studentName: 'Aahil Campbell',
			feedbacksBase: '/test-course/feedbacks',
			documents: [listedDocument],
			currentDocument: {
				id: 'CurrentDoc01',
				title: 'Current feedback',
				sharedWithStudent: true,
				updatedAtMillis: 1_730_000_000_000
			},
			hasMoreDocuments: true,
			documentsLoading: false,
			documentsLoadError: false,
			canUndo: false,
			canRedo: false
		});
	});

	it('represents a new document by identity instead of an ambiguous empty option', async () => {
		const result = await loadNewReviewPage(parent, '13');

		expect(result.kind).toBe('loaded');
		if (result.kind !== 'loaded') return;
		expect(result.data.workspaceNavbar).toMatchObject({
			kind: 'review',
			studentId: '13',
			feedbacksBase: '/test-course/feedbacks',
			currentDocument: {
				id: null,
				title: '',
				sharedWithStudent: false,
				updatedAtMillis: null
			},
			documents: [listedDocument],
			hasMoreDocuments: true
		});
	});
});
