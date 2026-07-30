import * as v from 'valibot';
import { ANNOTATION_TONES, RUBRIC_TONES } from '$lib/annotations/tone';
import {
	sourceExcerptContainsRegion,
	sourceExcerptSchema,
	sourceRegionSchema,
	type Annotation
} from '$lib/annotations/annotations';
import { localizedTextSchema, rubricSchema } from '$lib/grading/rubric-schema';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { generatedIdSchema } from '$lib/utils/generated-id';
import { LANGUAGE_SLUG } from '$lib/course/course-configuration-validation';
import { assessmentRevisionSchema } from './assessment-revision';
import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
import { SUBMISSION_CONTENT_LIMITS } from '$lib/submissions/submission-content-limits';
import { canonicalFileKeySchema } from '$lib/submissions/model/file-ref-schema';

const feedbackLanguageSchema = v.optional(
	v.nullable(v.pipe(v.string(), v.regex(LANGUAGE_SLUG))),
	null
);
const pointsSchema = v.pipe(v.number(), v.integer(), v.minValue(0), v.maxValue(MAX_GRADING_POINTS));
const gradeSchema = v.nullish(pointsSchema);
const draftItemSchema = v.object({
	id: generatedIdSchema,
	phraseId: v.nullish(generatedIdSchema),
	tone: v.picklist(RUBRIC_TONES),
	content: v.string()
});
const storedItemSchema = v.object({
	id: generatedIdSchema,
	phraseId: v.nullable(generatedIdSchema),
	tone: v.picklist(RUBRIC_TONES),
	content: v.string(),
	authorUserId: v.nullable(positiveSafeIntegerSchema)
});
const ratingSnapshotSchema = v.pipe(
	v.object({
		title: localizedTextSchema,
		descriptor: localizedTextSchema,
		points: pointsSchema,
		maxPoints: v.pipe(pointsSchema, v.minValue(1))
	}),
	v.check(({ points, maxPoints }) => points <= maxPoints, 'Rating points exceed its maximum')
);
const draftSelectionEntries = {
	items: v.array(draftItemSchema),
	pointsOverride: v.nullable(pointsSchema),
	comment: v.string(),
	grade: gradeSchema,
	ratingId: v.nullish(generatedIdSchema),
	reviewed: v.optional(v.boolean())
};
const draftSelectionSchema = v.pipe(
	v.object(draftSelectionEntries),
	v.check(
		(selection) => selection.grade == null || selection.ratingId == null,
		'grade and achievement level are mutually exclusive'
	)
);
const storedSelectionSchema = v.pipe(
	v.object({
		items: v.array(storedItemSchema),
		pointsOverride: v.nullable(pointsSchema),
		comment: v.string(),
		grade: v.nullable(pointsSchema),
		ratingId: v.nullable(generatedIdSchema),
		rating: v.nullable(ratingSnapshotSchema),
		reviewed: v.boolean()
	}),
	v.check(
		(selection) => selection.grade == null || selection.ratingId == null,
		'grade and achievement level are mutually exclusive'
	)
);

const draftAnnotationSchema = v.strictObject({
	id: generatedIdSchema,
	region: sourceRegionSchema,
	markdown: v.string(),
	tone: v.picklist(ANNOTATION_TONES),
	staffOnly: v.boolean(),
	categoryId: v.optional(generatedIdSchema),
	phraseId: v.optional(generatedIdSchema)
});
const storedAnnotationSchema = v.strictObject({
	...draftAnnotationSchema.entries,
	authorUserId: v.optional(positiveSafeIntegerSchema)
});
const sourceExcerptsSchema = v.record(generatedIdSchema, sourceExcerptSchema);

function excerptIdsBelongToAnnotations(value: unknown): boolean {
	const assessment = value as {
		fileAnnotations: Record<string, Annotation[]>;
		sourceExcerpts: Record<string, { firstLine: number; text: string }>;
	};
	const annotations = Object.values(assessment.fileAnnotations).flat();
	const annotationById = new Map(annotations.map((annotation) => [annotation.id, annotation]));
	if (annotationById.size !== annotations.length) return false;
	return Object.entries(assessment.sourceExcerpts).every(([id, excerpt]) => {
		const annotation = annotationById.get(id);
		if (!annotation) return false;
		return sourceExcerptContainsRegion(excerpt, annotation.region);
	});
}

function boundedSelections<TSchema extends v.GenericSchema>(schema: TSchema) {
	return v.pipe(
		v.record(generatedIdSchema, schema),
		v.check(
			(selections) => Object.keys(selections).length <= RUBRIC_LIMITS.categories,
			'Assessment has too many category selections'
		)
	);
}

export const assessmentDraftSchema = v.pipe(
	v.object({
		rubricRevision: v.optional(v.nullable(positiveSafeIntegerSchema)),
		feedbackLanguage: feedbackLanguageSchema,
		submissionId: v.nullable(positiveSafeIntegerSchema),
		selections: boundedSelections(draftSelectionSchema),
		fileAnnotations: v.record(canonicalFileKeySchema, v.array(draftAnnotationSchema)),
		sourceExcerpts: sourceExcerptsSchema,
		generalFeedback: v.string(),
		staffNotes: v.string(),
		finalGrade: gradeSchema
	}),
	v.check(
		(assessment) => excerptIdsBelongToAnnotations(assessment),
		'Source excerpts must belong to assessment annotations'
	)
);

const storedAssessmentSchema = v.pipe(
	v.object({
		rubricRevision: v.nullable(positiveSafeIntegerSchema),
		rubricStructureHash: v.nullable(v.pipe(v.string(), v.regex(/^[0-9a-f]{64}$/))),
		rubricSnapshot: v.nullable(rubricSchema),
		submissionId: v.nullable(positiveSafeIntegerSchema),
		memberIds: v.pipe(
			v.array(positiveSafeIntegerSchema),
			v.minLength(1),
			v.maxLength(SUBMISSION_CONTENT_LIMITS.submitters),
			v.check((ids) => new Set(ids).size === ids.length, 'Assessment member IDs must be unique')
		),
		feedbackLanguage: v.nullable(v.pipe(v.string(), v.regex(LANGUAGE_SLUG))),
		selections: boundedSelections(storedSelectionSchema),
		fileAnnotations: v.record(canonicalFileKeySchema, v.array(storedAnnotationSchema)),
		sourceExcerpts: sourceExcerptsSchema,
		generalFeedback: v.string(),
		staffNotes: v.string(),
		finalGrade: v.nullable(pointsSchema)
	}),
	v.check(
		(assessment) => excerptIdsBelongToAnnotations(assessment),
		'Source excerpts must belong to assessment annotations'
	)
);

export const assessmentRowSchema = v.pipe(
	v.object({
		exerciseId: positiveSafeIntegerSchema,
		studentId: positiveSafeIntegerSchema,
		assessment: storedAssessmentSchema,
		status: v.picklist(['DRAFT', 'READY', 'SENT']),
		graderUserId: positiveSafeIntegerSchema,
		sentAtMillis: v.nullable(positiveSafeIntegerSchema),
		sentByUserId: v.nullable(positiveSafeIntegerSchema),
		revision: assessmentRevisionSchema
	}),
	v.check(
		({ assessment, studentId }) => assessment.memberIds.includes(studentId),
		'Assessment member IDs must contain the primary student'
	)
);

export type AssessmentDraft = v.InferOutput<typeof assessmentDraftSchema>;
export type StoredAssessment = v.InferOutput<typeof storedAssessmentSchema>;
export type AssessmentRow = v.InferOutput<typeof assessmentRowSchema>;
