import * as v from 'valibot';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { boundedPageSchema, urlSafeBase64CursorSchema } from '$lib/http/pagination-schema';
import { generatedIdSchema } from '$lib/utils/generated-id';
import { courseStudentDisplaySchema } from '$lib/course/model/student-schema';
import {
	DOCUMENT_TITLE_MAX_CHARS,
	MAX_DOCUMENT_COMMENT_COUNT
} from '$lib/documents/document-limits';

export const DOCUMENT_PAGE_LIMIT = 50;
export const DOCUMENT_PAGE_MAX_LIMIT = 100;
export const DOCUMENT_CURSOR_MAX_CHARS = 2048;

const staffDocumentSortSchema = v.picklist(['modified', 'title', 'comments']);
const staffDocumentDirectionSchema = v.picklist(['asc', 'desc']);

const staffDocumentSummarySchema = v.pipe(
	v.object({
		id: generatedIdSchema,
		studentId: positiveSafeIntegerSchema,
		student: v.nullable(courseStudentDisplaySchema),
		title: v.pipe(v.string(), v.maxLength(DOCUMENT_TITLE_MAX_CHARS)),
		commentCount: v.pipe(
			v.number(),
			v.safeInteger(),
			v.minValue(0),
			v.maxValue(MAX_DOCUMENT_COMMENT_COUNT)
		),
		sharedWithStudent: v.boolean(),
		updatedAtMillis: positiveSafeIntegerSchema
	}),
	v.check(
		(summary) => summary.student === null || summary.student.id === summary.studentId,
		'Document student must match the document student ID'
	)
);

const staffDocumentCursorSchema = urlSafeBase64CursorSchema(DOCUMENT_CURSOR_MAX_CHARS);

export const staffDocumentPageSchema = boundedPageSchema(
	staffDocumentSummarySchema,
	DOCUMENT_PAGE_MAX_LIMIT,
	staffDocumentCursorSchema
);

export const staffDocumentPageInputSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	studentId: v.optional(positiveSafeIntegerSchema),
	hasContent: v.optional(v.boolean()),
	sort: staffDocumentSortSchema,
	direction: staffDocumentDirectionSchema,
	limit: v.optional(
		v.pipe(v.number(), v.safeInteger(), v.minValue(1), v.maxValue(DOCUMENT_PAGE_MAX_LIMIT))
	),
	cursor: v.optional(staffDocumentCursorSchema)
});

export type StaffDocumentSummary = v.InferOutput<typeof staffDocumentSummarySchema>;
export type StaffDocumentPage = v.InferOutput<typeof staffDocumentPageSchema>;
type StaffDocumentSort = v.InferOutput<typeof staffDocumentSortSchema>;
type StaffDocumentDirection = v.InferOutput<typeof staffDocumentDirectionSchema>;

export type StaffDocumentPageRequest = {
	courseId: number;
	studentId?: number;
	hasContent?: boolean;
	sort?: StaffDocumentSort;
	direction?: StaffDocumentDirection;
	limit?: number;
	cursor?: string;
};

export type StaffDocumentPageInput = v.InferOutput<typeof staffDocumentPageInputSchema>;

export type StaffDocumentPageLoader = (input: StaffDocumentPageInput) => Promise<StaffDocumentPage>;
