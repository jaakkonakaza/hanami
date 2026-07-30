import type { LoadedFile } from '$lib/review/review-files';
import type { GradingStudentData } from './model/grading-student';

export type InitialGradingStudent =
	| {
			studentId: number;
			/** The submission the row answers for; a mount must refuse the row once the queue entry
			 *  names a different submission. */
			submissionId: number | null;
			status: 'ready';
			data: GradingStudentData;
			initialFiles: LoadedFile[];
	  }
	| { studentId: number; status: 'error' };

/** Hiding the link is the only guard: the archive endpoint streams any submission it is asked for,
 *  so this cap keeps the UI from offering a zip of a pathologically large upload. */
const MAX_SUBMISSION_ARCHIVE_FILES = 500;

export function submissionArchiveUrl(
	slug: string,
	exerciseId: number,
	entry: { studentId: number; submissionId: number | null },
	submission: { fileCount: number } | null
): string | null {
	if (entry.submissionId === null || submission === null) return null;
	if (submission.fileCount === 0 || submission.fileCount > MAX_SUBMISSION_ARCHIVE_FILES) {
		return null;
	}
	return `/${slug}/grading/${exerciseId}/submissions/${entry.submissionId}/archive?student=${entry.studentId}`;
}
