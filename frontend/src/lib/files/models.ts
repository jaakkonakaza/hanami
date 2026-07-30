import type { Annotation } from '$lib/annotations/annotations';
import type { LineData } from './highlight-model';

export type ImageData = {
	dataUrl: string | null;
	aplusUrl: string;
};

export type DownloadData = {
	aplusUrl: string;
	source: 'file' | 'archive';
};

export type FilePreview =
	| { kind: 'code'; code: LineData; image?: never; download?: never }
	| { kind: 'image'; code: LineData; image: ImageData; download?: never }
	| { kind: 'download'; code: LineData; image?: never; download: DownloadData };

export type FileData = FilePreview & {
	id: string;
	filename: string;
	folder: string;
	assignmentName: string;
	assignmentHtmlUrl: string;
	aplusFeedback: string;
	submissionTags: string[];
	points: number;
	maxPoints: number;
	weekId: number;
	folderId: string;
	annotations: Annotation[];
	unchangedLines: number[];
	matchesTemplate: boolean;
};
