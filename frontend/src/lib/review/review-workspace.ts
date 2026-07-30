import type { CourseStudent, CourseStudentList } from '$lib/course/model/student';
import type { Week } from '$lib/course/model/progress';
import type { Document } from '$lib/documents/schema';
import type { LoadedFile } from '$lib/review/review-files';
import type { UserPreferences } from '$lib/settings/preferences';
import type { StreamedRegion, StreamedRegionSource } from '$lib/navigation/streamed-region';
import type { StaffDocumentPage, StaffDocumentSummary } from '$lib/documents/document-page';

export type ReviewDocumentSummary = StaffDocumentSummary;

export type ReviewStudent = CourseStudent;
export type ReviewStudentList = CourseStudentList;

export type ReviewWorkspaceData = {
	columnLeftPercent: number;
	asideWidth: number;
	course: { id: number; slug: string } | null;
	documentsRegion: StreamedRegionSource<StaffDocumentPage>;
	studentNameRegion: StreamedRegionSource<string | null>;
	/** The course structure alone, shown until the student-enriched tree lands. */
	weeksRegion: StreamedRegionSource<Week[]>;
	studentWeeksRegion: StreamedRegionSource<Week[]>;
	isMac: boolean;
	lang: string;
	preferences?: UserPreferences;
	studentId: string;
	studentSwitcher: Promise<StreamedRegion<ReviewStudentList>>;
};

export type ReviewWorkspaceDocument = {
	document: Document;
	documentId: string | null;
	updatedAtMillis?: number | null;
	filesRegion?: StreamedRegionSource<LoadedFile[]>;
};

export type ReviewRemovalPrompt = {
	title: string;
	body: string;
	keep: () => void;
	remove: () => void;
};
