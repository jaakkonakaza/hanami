import type { FilePreview } from '$lib/files/models';
import type { FileRef } from '$lib/submissions/model/file-ref';

export type LoadedFile = FilePreview & {
	key: string;
	ref: FileRef;
	filename: string;
	submissionTime: string | null;
	grade: number;
	maxPoints: number;
	submissionHtmlUrl: string;
	aplusFeedback?: string;
	submissionTags: string[];
	unchangedLines: number[];
	matchesTemplate: boolean;
};

export type LoadFilesInput = {
	courseId: number;
	weekId: number;
	module: string;
	exerciseId: number;
	submissionId: number;
	filenames: string[];
};

export type SubmissionFilesInput = Omit<LoadFilesInput, 'courseId' | 'filenames'>;

export type LoadFilesFn = (input: LoadFilesInput) => Promise<LoadedFile[]>;
