import * as v from 'valibot';
import {
	sourceExcerptContainsRegion,
	sourceExcerptSchema,
	sourceRegionSchema
} from '$lib/annotations/annotations';
import type { FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { boundedPageSchema } from '$lib/http/pagination-schema';
import { generatedIdSchema } from '$lib/utils/generated-id';
import { LANGUAGE_SLUG } from '$lib/course/course-configuration-validation';
import {
	studentAssessmentCursorSchema,
	studentDocumentCursorSchema,
	STUDENT_ASSESSMENT_PAGE_LIMIT,
	STUDENT_DOCUMENT_PAGE_LIMIT,
	STUDENT_FEEDBACK_PAGE_LIMIT
} from '$lib/feedback/student-feedback-pagination';
import {
	getCoursesCourseIdMyAssessments,
	getCoursesCourseIdMyAssessmentsAssessmentRef,
	getCoursesCourseIdMyDocuments
} from '$lib/server/generated/backend-api';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
import { localizedTextSchema } from '$lib/grading/rubric-schema';
import { ANNOTATION_TONES, RUBRIC_TONES } from '$lib/annotations/tone';
import { canonicalFileKeySchema } from '$lib/submissions/model/file-ref-schema';

const studentDocumentSummarySchema = v.object({
	id: generatedIdSchema,
	updatedAtMillis: positiveSafeIntegerSchema,
	title: v.string(),
	commentCount: v.pipe(v.number(), v.safeInteger(), v.minValue(0))
});

const studentDocumentPageSchema = boundedPageSchema(
	studentDocumentSummarySchema,
	STUDENT_DOCUMENT_PAGE_LIMIT,
	studentDocumentCursorSchema
);

const pointsSchema = v.pipe(
	v.number(),
	v.finite(),
	v.safeInteger(),
	v.minValue(0),
	v.maxValue(MAX_GRADING_POINTS)
);
const positivePointsSchema = v.pipe(pointsSchema, v.minValue(1));
const studentAssessmentSummarySchema = v.object({
	assessmentRef: studentAssessmentCursorSchema,
	exerciseId: positiveSafeIntegerSchema,
	rubricTitle: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.titleChars)),
	totalPoints: pointsSchema,
	maxPoints: positivePointsSchema,
	sentAtMillis: positiveSafeIntegerSchema
});
const unroundedPointsSchema = v.pipe(v.number(), v.finite(), v.minValue(0));
const ratingSchema = v.pipe(
	v.object({
		title: localizedTextSchema,
		descriptor: localizedTextSchema,
		points: pointsSchema,
		maxPoints: positivePointsSchema
	}),
	v.check(({ points, maxPoints }) => points <= maxPoints, 'Rating points exceed its maximum')
);
const phraseTextsSchema = v.pipe(
	v.record(generatedIdSchema, localizedTextSchema),
	v.check(
		(phrases) => Object.keys(phrases).length <= RUBRIC_LIMITS.phrases,
		'Assessment category has too many phrase snapshots'
	)
);
const categorySchema = v.pipe(
	v.object({
		id: generatedIdSchema,
		title: localizedTextSchema,
		points: v.nullable(pointsSchema),
		maxPoints: positivePointsSchema,
		phraseTexts: phraseTextsSchema,
		rating: v.nullable(ratingSchema),
		items: v.array(
			v.object({
				id: generatedIdSchema,
				content: v.string(),
				phraseId: v.nullable(generatedIdSchema),
				tone: v.picklist(RUBRIC_TONES)
			})
		),
		comment: v.string()
	}),
	v.check(
		({ points, maxPoints }) => points === null || points <= maxPoints,
		'Category points exceed its maximum'
	),
	v.check(({ items, phraseTexts }) => {
		const referencedSnapshots = new Set(
			items
				.filter(({ content }) => content.trim() === '')
				.map(({ phraseId }) => phraseId)
				.filter((phraseId): phraseId is string => phraseId !== null)
		);
		return (
			Object.keys(phraseTexts).every((phraseId) => referencedSnapshots.has(phraseId)) &&
			[...referencedSnapshots].every((phraseId) => phraseId in phraseTexts)
		);
	}, 'Phrase snapshots must match referenced phrase items')
);
const studentAnnotationSchema = v.strictObject({
	id: generatedIdSchema,
	region: sourceRegionSchema,
	markdown: v.string(),
	tone: v.picklist(ANNOTATION_TONES),
	categoryId: v.optional(generatedIdSchema),
	phraseId: v.optional(generatedIdSchema)
});
const storedStudentAssessmentSchema = v.pipe(
	v.object({
		exerciseId: positiveSafeIntegerSchema,
		feedbackLanguage: v.pipe(v.string(), v.regex(LANGUAGE_SLUG)),
		rubricTitle: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.titleChars)),
		totalPoints: pointsSchema,
		unroundedTotal: unroundedPointsSchema,
		maxPoints: positivePointsSchema,
		type: v.picklist(['matrix', 'points', 'scale']),
		aggregation: v.picklist(['sum', 'average']),
		overridden: v.boolean(),
		sentAtMillis: v.nullable(positiveSafeIntegerSchema),
		categories: v.pipe(v.array(categorySchema), v.maxLength(RUBRIC_LIMITS.categories)),
		generalFeedback: v.string(),
		fileAnnotations: v.record(canonicalFileKeySchema, v.array(studentAnnotationSchema)),
		sourceExcerpts: v.record(generatedIdSchema, sourceExcerptSchema)
	}),
	v.check(
		({ totalPoints, unroundedTotal, maxPoints }) =>
			totalPoints <= maxPoints &&
			unroundedTotal <=
				maxPoints + Number.EPSILON * Math.max(1, maxPoints) * RUBRIC_LIMITS.categories,
		'Assessment points exceed its maximum'
	),
	v.check(
		({ categories }) =>
			new Set(categories.map(({ id }) => id)).size === categories.length &&
			new Set(categories.flatMap(({ items }) => items.map(({ id }) => id))).size ===
				categories.reduce((count, { items }) => count + items.length, 0),
		'Assessment category and item IDs must be unique'
	),
	v.check(({ fileAnnotations, sourceExcerpts }) => {
		const annotations = Object.values(fileAnnotations).flat();
		const annotationById = new Map(annotations.map((annotation) => [annotation.id, annotation]));
		if (annotationById.size !== annotations.length) return false;
		return Object.entries(sourceExcerpts).every(([id, excerpt]) => {
			const annotation = annotationById.get(id);
			if (!annotation) return false;
			return sourceExcerptContainsRegion(excerpt, annotation.region);
		});
	}, 'Source excerpts must cover their student-visible annotations')
);

const studentAssessmentPageSchema = boundedPageSchema(
	studentAssessmentSummarySchema,
	STUDENT_ASSESSMENT_PAGE_LIMIT,
	studentAssessmentCursorSchema
);

export type StoredStudentAssessment = v.InferOutput<typeof storedStudentAssessmentSchema>;
type StudentDocumentSummary = v.InferOutput<typeof studentDocumentSummarySchema>;
type StudentAssessmentSummary = v.InferOutput<typeof studentAssessmentSummarySchema>;

export type StudentFeedbackListItem =
	| ({ kind: 'document'; occurredAtMillis: number } & StudentDocumentSummary)
	| ({ kind: 'assessment'; occurredAtMillis: number } & StudentAssessmentSummary);

export async function loadStudentAssessment(
	ctx: FetchContext,
	courseId: number,
	assessmentRef: string
): Promise<StoredStudentAssessment> {
	const response = await backendOperation(
		getCoursesCourseIdMyAssessmentsAssessmentRef({
			client: createBackendClient(ctx),
			path: { courseId, assessmentRef }
		})
	);
	if (!response.data) {
		throw backendResponseError(response.error, response.response);
	}
	return validateBackendData(response.response, () =>
		v.parse(storedStudentAssessmentSchema, response.data)
	);
}

function mergeStudentFeedback(
	documents: StudentDocumentSummary[],
	assessments: StudentAssessmentSummary[]
): StudentFeedbackListItem[] {
	const merged: StudentFeedbackListItem[] = [];
	let documentIndex = 0;
	let assessmentIndex = 0;
	while (documentIndex < documents.length || assessmentIndex < assessments.length) {
		const document = documents[documentIndex];
		const assessment = assessments[assessmentIndex];
		if (assessment && (!document || assessment.sentAtMillis >= document.updatedAtMillis)) {
			merged.push({
				kind: 'assessment',
				...assessment,
				occurredAtMillis: assessment.sentAtMillis
			});
			assessmentIndex += 1;
		} else if (document) {
			merged.push({
				kind: 'document',
				...document,
				occurredAtMillis: document.updatedAtMillis
			});
			documentIndex += 1;
		}
	}
	return merged;
}

function encodeDocumentCursor(item: StudentDocumentSummary): string {
	return `${item.updatedAtMillis}:${item.id}`;
}

export async function loadStudentFeedback(
	ctx: FetchContext,
	courseId: number,
	assessmentCursor: string | null = null,
	documentCursor: string | null = null
) {
	const client = createBackendClient(ctx);
	const [documents, assessments] = await Promise.all([
		backendOperation(
			getCoursesCourseIdMyDocuments({
				client,
				path: { courseId },
				query: { cursor: documentCursor ?? undefined }
			})
		),
		backendOperation(
			getCoursesCourseIdMyAssessments({
				client,
				path: { courseId },
				query: { cursor: assessmentCursor ?? undefined }
			})
		)
	]);
	if (!documents.data) {
		throw backendResponseError(documents.error, documents.response);
	}
	if (!assessments.data) {
		throw backendResponseError(assessments.error, assessments.response);
	}
	const assessmentPage = validateBackendData(assessments.response, () =>
		v.parse(studentAssessmentPageSchema, assessments.data)
	);
	const documentPage = validateBackendData(documents.response, () =>
		v.parse(studentDocumentPageSchema, documents.data)
	);
	const candidates = mergeStudentFeedback(documentPage.items, assessmentPage.items);
	const items = candidates.slice(0, STUDENT_FEEDBACK_PAGE_LIMIT);
	const lastDocument = items.findLast((item) => item.kind === 'document');
	const lastAssessment = items.findLast((item) => item.kind === 'assessment');
	const hasMore =
		candidates.length > STUDENT_FEEDBACK_PAGE_LIMIT ||
		documentPage.nextCursor !== null ||
		assessmentPage.nextCursor !== null;
	return {
		items,
		nextCursor: hasMore
			? {
					document: lastDocument ? encodeDocumentCursor(lastDocument) : documentCursor,
					assessment: lastAssessment ? lastAssessment.assessmentRef : assessmentCursor
				}
			: null
	};
}
