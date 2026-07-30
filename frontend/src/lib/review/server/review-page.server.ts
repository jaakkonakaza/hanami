import type { Cookies } from '@sveltejs/kit';
import type { Me } from '$lib/auth/session';
import { courseLang } from '$lib/course/course.server';
import type { Course } from '$lib/course/model/course';
import { findDocument, findMyDocument, type SharedDocument } from '$lib/documents/documents.server';
import type { StaffDocumentPage, StaffDocumentSummary } from '$lib/documents/document-page';
import { loadCourseStudents } from '$lib/course/course.server';
import { EMPTY_COURSE_STUDENT_LIST } from '$lib/course/model/student';
import { courseWorkspaceNavbarBack } from '$lib/navbar/navbar';
import { reviewNavbarViewModel } from '$lib/navbar/workspace-navbar';
import { requestContext } from '$lib/server/backend';
import type { UserPreferences } from '$lib/settings/preferences';
import { deserializeDocument } from '$lib/documents/schema';
import type { LoadedFile } from '../review-files';
import { preloadDocumentFiles, REVIEW_FILE_PRELOAD_TIMEOUT_MS } from './review-files.server';
import { emptyDocument, staffReviewData } from './review-load.server';
import {
	prepareStreamedRegion,
	settleStreamedRegion,
	streamedRegionOf,
	type StreamedRegionSource
} from '$lib/navigation/streamed-region';

type ReviewPageParent = {
	course: Course | null;
	me: Me | null;
	aplusUrl: string | null;
	preferences: UserPreferences;
};

const cookieNumber = (cookies: Cookies, name: string, fallback: number): number => {
	const value = Number(cookies.get(name));
	return Number.isFinite(value) ? value : fallback;
};

function studentSwitcherRegion(parent: ReviewPageParent, course: Course) {
	const ctx = requestContext();
	return settleStreamedRegion(
		loadCourseStudents(ctx, course, parent.me?.userId, parent.preferences),
		{
			region: 'review-student-switcher',
			requestId: ctx.requestId
		}
	);
}

function unavailableReviewData(cookies: Cookies) {
	return {
		course: null,
		lang: 'en',
		readOnly: false as const,
		weeksRegion: streamedRegionOf([]),
		studentWeeksRegion: streamedRegionOf([]),
		studentId: '',
		studentNameRegion: streamedRegionOf<string | null>(null),
		columnLeftPercent: cookieNumber(cookies, 'review-files-percent', 20),
		asideWidth: cookieNumber(cookies, 'review-comments-width', 400),
		documentData: { document: emptyDocument(''), documentId: null, updatedAtMillis: null },
		filesRegion: streamedRegionOf([] as LoadedFile[]),
		documentsRegion: streamedRegionOf({ items: [], nextCursor: null } satisfies StaffDocumentPage),
		studentSwitcher: Promise.resolve({ ok: true as const, value: EMPTY_COURSE_STUDENT_LIST }),
		sharedDocument: null as SharedDocument | null,
		workspaceNavbar: undefined,
		hideCourseTabs: true
	};
}

/**
 * Undefined keeps the navbar's name skeleton while the lookup streams; a failed lookup settles to
 * null so the fallback shows the student id instead of a skeleton that never resolves.
 */
function initialStudentName(
	region: StreamedRegionSource<string | null>
): string | null | undefined {
	return region.result ? (region.result.ok ? region.result.value : null) : undefined;
}

/** The grace-settled documents, for the server-rendered navbar's switcher options. */
function initialDocuments(region: StreamedRegionSource<StaffDocumentPage>): StaffDocumentSummary[] {
	return region.result?.ok ? region.result.value.items : [];
}

function hasMoreDocuments(region: StreamedRegionSource<StaffDocumentPage>): boolean {
	return region.result?.ok === true && region.result.value.nextCursor !== null;
}

export async function loadExistingReviewPage(parent: ReviewPageParent, documentId: string) {
	const ctx = requestContext();
	const fallback = unavailableReviewData(ctx.cookies);
	const { course, aplusUrl } = parent;
	if (!course) return { kind: 'loaded' as const, data: fallback };

	const navbarBack = courseWorkspaceNavbarBack(course);

	if (course.role === 'STUDENT') {
		const sharedDocument = await findMyDocument(ctx, course.id, documentId);
		if (!sharedDocument) return { kind: 'not_found' as const };
		return {
			kind: 'loaded' as const,
			data: {
				...fallback,
				course,
				navbarBack,
				lang: courseLang(course),
				readOnly: true as const,
				sharedDocument
			}
		};
	}

	const record = await findDocument(ctx, course.id, documentId);
	if (!record) return { kind: 'not_found' as const };
	const document = deserializeDocument(record.document);
	const reviewDataPromise = staffReviewData(ctx, course, String(record.studentId), {
		document,
		documentId: record.id,
		updatedAtMillis: record.updatedAtMillis
	});
	const studentSwitcher = studentSwitcherRegion(parent, course);
	const filesRegionPromise = prepareStreamedRegion(
		settleStreamedRegion(preloadDocumentFiles(ctx, course, aplusUrl ?? '', document), {
			region: 'review-files',
			requestId: ctx.requestId
		}),
		{ kind: 'grace', waitMs: REVIEW_FILE_PRELOAD_TIMEOUT_MS }
	);
	const reviewData = await reviewDataPromise;
	const filesRegion = await filesRegionPromise;
	const feedbacksBase = `/${course.slug}/feedbacks`;
	return {
		kind: 'loaded' as const,
		data: {
			...reviewData,
			filesRegion,
			studentSwitcher,
			workspaceNavbar: reviewNavbarViewModel({
				studentId: String(record.studentId),
				studentName: initialStudentName(reviewData.studentNameRegion),
				feedbacksBase,
				documents: initialDocuments(reviewData.documentsRegion),
				currentDocument: {
					id: record.id,
					title: document.title,
					sharedWithStudent: document.sharedWithStudent === true,
					updatedAtMillis: record.updatedAtMillis
				},
				hasMoreDocuments: hasMoreDocuments(reviewData.documentsRegion),
				documentsLoading: false,
				documentsLoadError: false,
				canUndo: false,
				canRedo: false
			}),
			navbarBack,
			columnLeftPercent: fallback.columnLeftPercent,
			asideWidth: fallback.asideWidth,
			sharedDocument: null as SharedDocument | null
		}
	};
}

export async function loadNewReviewPage(parent: ReviewPageParent, studentId: string | null) {
	const ctx = requestContext();
	const fallback = unavailableReviewData(ctx.cookies);
	const { course } = parent;
	if (!course) return { kind: 'loaded' as const, data: fallback };
	if (course.role === 'STUDENT') return { kind: 'student_forbidden' as const, course };
	if (!studentId || !/^[1-9]\d*$/.test(studentId) || !Number.isSafeInteger(Number(studentId))) {
		return { kind: 'not_found' as const };
	}

	const studentSwitcher = studentSwitcherRegion(parent, course);
	const reviewData = await staffReviewData(ctx, course, studentId, {
		document: emptyDocument(studentId),
		documentId: null,
		updatedAtMillis: null
	});
	const feedbacksBase = `/${course.slug}/feedbacks`;
	return {
		kind: 'loaded' as const,
		data: {
			...reviewData,
			filesRegion: streamedRegionOf([] as LoadedFile[]),
			studentSwitcher,
			workspaceNavbar: reviewNavbarViewModel({
				studentId,
				studentName: initialStudentName(reviewData.studentNameRegion),
				feedbacksBase,
				documents: initialDocuments(reviewData.documentsRegion),
				currentDocument: {
					id: null,
					title: '',
					sharedWithStudent: false,
					updatedAtMillis: null
				},
				hasMoreDocuments: hasMoreDocuments(reviewData.documentsRegion),
				documentsLoading: false,
				documentsLoadError: false,
				canUndo: false,
				canRedo: false
			}),
			navbarBack: courseWorkspaceNavbarBack(course),
			columnLeftPercent: fallback.columnLeftPercent,
			asideWidth: fallback.asideWidth,
			sharedDocument: null as SharedDocument | null
		}
	};
}
