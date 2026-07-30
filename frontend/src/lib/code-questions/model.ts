import type * as v from 'valibot';
import type { Annotation } from '$lib/annotations/annotations';
import type {
	codeQuestionDetailSchema,
	codeQuestionFileManifestSchema,
	codeQuestionFilesChangedSchema,
	codeQuestionListSchema,
	codeQuestionSchema,
	codeQuestionSummarySchema
} from './schema';

export type CodeQuestion = v.InferOutput<typeof codeQuestionSchema>;
export type CodeQuestionSummary = v.InferOutput<typeof codeQuestionSummarySchema>;
export type CodeQuestionDetail = v.InferOutput<typeof codeQuestionDetailSchema>;
export type CodeQuestionList = v.InferOutput<typeof codeQuestionListSchema>;
export type CodeQuestionFileManifest = v.InferOutput<typeof codeQuestionFileManifestSchema>;
export type CodeQuestionFilesChanged = v.InferOutput<typeof codeQuestionFilesChangedSchema>;

export type LoadedCodeQuestionFile = {
	id: string;
	path: string;
	lines: import('$lib/files/highlight-model').LineData;
};

export type CodeQuestionAnnotations = Record<string, Annotation[]>;
