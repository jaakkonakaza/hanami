import type { Document } from '$lib/documents/schema';
import type { Assignment, Week } from '$lib/course/model/progress';
import { countNonEmptyAnnotations } from './review-document';
import { fileKey, pin, type FileLocator, type FileRef } from '$lib/submissions/model/file-ref';

export type VersionOption = {
	exerciseId: number;
	submissionId: number;
	assignmentName: string;
	submissionTime: string;
	grade: number;
	maxPoints: number;
	isBest: boolean;
	commentCount: number;
};

export function resolveReviewFile(weeks: Week[], locator: FileLocator): FileRef | null {
	const week = weeks.find((candidate) => candidate.id === locator.weekId);
	if (!week) return null;
	if (locator.exerciseId != null) {
		const assignment = week.assignments.find((candidate) => candidate.id === locator.exerciseId);
		return assignment && assignment.bestSubmissionId !== null
			? pin(locator, assignment.id, assignment.bestSubmissionId)
			: null;
	}
	const latest = week.moduleFiles[locator.module]?.find(
		(file) => file.filename === locator.filename
	);
	if (latest?.exerciseId != null && latest.submissionId != null) {
		return pin(locator, latest.exerciseId, latest.submissionId);
	}
	const assignment = week.assignments.find(
		(candidate) =>
			candidate.moduleName === locator.module &&
			candidate.submittableFileNames.includes(locator.filename) &&
			candidate.bestSubmissionId !== null
	);
	return assignment?.bestSubmissionId != null
		? pin(locator, assignment.id, assignment.bestSubmissionId)
		: null;
}

export function reviewFileVersions(
	weeks: Week[],
	document: Document,
	base: { weekId: number; module: string; filename: string },
	assignmentName: (assignment: Assignment) => string
): VersionOption[] {
	const week = weeks.find((candidate) => candidate.id === base.weekId);
	if (!week) return [];
	return week.assignments
		.filter(
			(assignment) =>
				assignment.moduleName === base.module &&
				assignment.submittableFileNames.includes(base.filename)
		)
		.flatMap((assignment) =>
			[...assignment.submissionsWithPoints]
				.sort((a, b) => (Date.parse(b.submissionTime) || 0) - (Date.parse(a.submissionTime) || 0))
				.map((submission) => ({
					exerciseId: assignment.id,
					submissionId: submission.id,
					assignmentName: assignmentName(assignment),
					submissionTime: submission.submissionTime,
					grade: submission.grade,
					maxPoints: assignment.maxPoints,
					isBest: assignment.bestSubmissionId === submission.id,
					commentCount: countNonEmptyAnnotations(
						document.fileAnnotations[fileKey(pin(base, assignment.id, submission.id))]
					)
				}))
		);
}
