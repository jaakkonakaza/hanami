import type { PageData } from './$types';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { EMPTY_COURSE_STUDENT_LIST } from '$lib/course/model/student';
import { emptyDocument } from '$lib/review/server/review-load.server';
import { streamedRegionOf } from '$lib/navigation/streamed-region';
import type { Course } from '$lib/course/model/course';

type StaffReviewPageData = Extract<PageData, { readOnly: false; course: Course }>;

export function reviewCourse(id = 78): Course {
	return {
		id,
		slug: 'test-course',
		name: 'Test Course',
		languages: ['en'],
		highlightLanguages: ['python'],
		role: 'TEACHER',
		available: true
	};
}

export function reviewPageData(overrides: Partial<StaffReviewPageData> = {}): StaffReviewPageData {
	return {
		signin: false,
		aplusUrl: 'https://aplus.example',
		preferences: EMPTY_USER_PREFERENCES,
		viewport: 'wide' as const,
		me: {
			userId: 1,
			username: 'teacher',
			fullName: 'Test Teacher',
			email: null
		},
		isMac: false,
		docsUrl: 'https://docs.example',
		ltiError: null,
		ltiRequestId: undefined,
		course: reviewCourse(),
		navbarBack: { href: '/test-course', label: 'Test Course' },
		lang: 'en',
		readOnly: false,
		weeksRegion: streamedRegionOf([]),
		studentWeeksRegion: streamedRegionOf([]),
		studentId: '42',
		studentNameRegion: streamedRegionOf<string | null>('Test Student'),
		columnLeftPercent: 20,
		asideWidth: 400,
		documentData: {
			document: emptyDocument('42'),
			documentId: null,
			updatedAtMillis: null
		},
		filesRegion: streamedRegionOf([]),
		documentsRegion: streamedRegionOf({ items: [], nextCursor: null }),
		studentSwitcher: Promise.resolve({ ok: true as const, value: EMPTY_COURSE_STUDENT_LIST }),
		sharedDocument: null,
		workspaceNavbar: {
			kind: 'review',
			studentId: '42',
			studentName: 'Test Student',
			feedbacksBase: '/test-course/feedbacks',
			documents: [
				{
					id: 'document-1',
					studentId: 42,
					student: null,
					title: 'Feedback',
					commentCount: 0,
					sharedWithStudent: false,
					updatedAtMillis: 1
				}
			],
			currentDocument: {
				id: 'document-1',
				title: 'Feedback',
				sharedWithStudent: false,
				updatedAtMillis: 1
			},
			hasMoreDocuments: false,
			documentsLoading: false,
			documentsLoadError: false,
			canUndo: false,
			canRedo: false
		},
		hideCourseTabs: true,
		...overrides
	};
}

export function highlightedCodeLines(lines: readonly string[]) {
	return {
		paletteId: 'test',
		palette: [
			{
				colorLight: '#1f2328',
				colorDark: '#e6edf3',
				colorGithubLight: undefined,
				colorGithubDark: undefined,
				colorCatppuccinLatte: undefined,
				colorCatppuccinMocha: undefined
			}
		],
		lines: lines.map((text, index) => ({
			line: index + 1,
			isTemplate: false,
			tokens: [{ text, style: 0 }]
		}))
	};
}
