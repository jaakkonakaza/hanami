import type { AnnotationTone } from '$lib/annotations/models';
import { isAnnotationTone } from '$lib/annotations/tone';
import { courseLang } from '$lib/course/course.server';
import type { Course } from '$lib/course/model/course';
import {
	assessmentFeedbackGroups,
	assessmentFeedbackNumberLocale,
	assessmentFeedbackTotalHeading,
	assessmentFeedbackUnratedLabel,
	renderAnnotationFeedback,
	type AssessmentFeedbackItem,
	type AssessmentFeedbackView
} from '$lib/grading/assessment-feedback';
import type { SanitizedHtml } from '$lib/html/sanitized-html';
import { requestContext, type FetchContext } from '$lib/server/backend';
import { listDocuments } from '$lib/documents/documents.server';
import { loadCourseStudents } from '$lib/course/course.server';
import type { CourseStudentList } from '$lib/course/model/student';
import { renderStaticMarkdown } from '$lib/server/static-markdown';
import type { UserPreferences } from '$lib/settings/preferences';
import {
	loadStudentAssessment,
	loadStudentFeedback,
	type StoredStudentAssessment
} from './student-feedback.server';
import { EMPTY_COURSE_STUDENT_LIST } from '$lib/course/model/student';
import { localized } from '$lib/grading/rubric';
import { renderSourceExcerpt } from '$lib/static-code/source-excerpt.server';

export type RenderedStudentAssessment = Omit<
	StoredStudentAssessment,
	'categories' | 'generalFeedback' | 'fileAnnotations' | 'sourceExcerpts'
> & {
	feedback: AssessmentFeedbackView;
	files: { key: string; annotationIds: string[] }[];
};

export type FeedbackPageDependencies = {
	loadStudentFeedback: typeof loadStudentFeedback;
	loadStudents: (
		ctx: FetchContext,
		course: Course,
		userId: number | undefined,
		preferences: UserPreferences,
		requestedTags?: string[]
	) => Promise<CourseStudentList>;
	loadDocuments: typeof listDocuments;
	renderMarkdown: (markdown: string) => Promise<SanitizedHtml>;
};

export type FeedbackPageInput = {
	ctx: FetchContext;
	course: Course | null;
	userId: number | undefined;
	preferences: UserPreferences;
	requestedTags: string[] | undefined;
	aplusUrl: string | null;
	assessmentCursor: string | null;
	documentCursor: string | null;
	staffStudentId: number | null;
};

export type FeedbackPageRequest = Omit<FeedbackPageInput, 'ctx'>;

export class FeedbackPageService {
	constructor(private readonly dependencies: FeedbackPageDependencies) {}

	async load(input: FeedbackPageInput) {
		if (!input.course) return { course: null, lang: 'en', staff: null, student: null };
		const course = input.course;
		const lang = courseLang(course);
		if (course.role === 'STUDENT') {
			const student = this.dependencies
				.loadStudentFeedback(input.ctx, course.id, input.assessmentCursor, input.documentCursor)
				.then((page) => page);
			return {
				course,
				lang,
				staff: null,
				student
			};
		}

		const studentList = this.dependencies.loadStudents(
			input.ctx,
			course,
			input.userId,
			input.preferences,
			input.requestedTags
		);
		void studentList.catch(() => {});
		const documentPage = await this.dependencies.loadDocuments(input.ctx, course.id, {
			...(input.staffStudentId !== null ? { studentId: input.staffStudentId } : {}),
			hasContent: true,
			sort: 'modified',
			direction: 'desc',
			limit: 50
		});
		const staffInitial = {
			...EMPTY_COURSE_STUDENT_LIST,
			documents: documentPage.items,
			documentNextCursor: documentPage.nextCursor,
			aplusUrl: input.aplusUrl
		};
		return {
			course,
			lang,
			staffInitial,
			staff: studentList.then((students) => ({
				...students,
				documents: documentPage.items,
				documentNextCursor: documentPage.nextCursor,
				aplusUrl: input.aplusUrl
			})),
			student: null
		};
	}

	async renderAssessment(assessment: StoredStudentAssessment): Promise<RenderedStudentAssessment> {
		const { generalFeedback, categories, fileAnnotations, sourceExcerpts, ...rest } = assessment;
		const lang = assessment.feedbackLanguage;
		const annotationsByCategory = await renderAnnotationFeedback(
			fileAnnotations,
			sourceExcerpts,
			this.dependencies.renderMarkdown,
			renderSourceExcerpt
		);
		return {
			...rest,
			files: Object.entries(fileAnnotations).flatMap(([key, annotations]) => {
				const annotationIds = annotations
					.filter((annotation) => annotation.markdown.trim() !== '')
					.map((annotation) => annotation.id);
				return annotationIds.length > 0 ? [{ key, annotationIds }] : [];
			}),
			feedback: {
				numberLocale: assessmentFeedbackNumberLocale(lang),
				unratedLabel: assessmentFeedbackUnratedLabel(lang),
				generalFeedbackHtml: await this.renderOptional(generalFeedback),
				categories: await Promise.all(
					categories.map(
						async ({ id, title, points, maxPoints, rating, phraseTexts, items, comment }) => {
							const renderedItems: AssessmentFeedbackItem[] = await Promise.all(
								items
									.map((item) => ({
										...item,
										content:
											item.content.trim() || !item.phraseId
												? item.content
												: localized(phraseTexts[item.phraseId] ?? {}, lang)
									}))
									.filter((item) => item.content !== '')
									.map(async (item) => ({
										id: item.id,
										tone: this.tone(item.tone),
										contentHtml: await this.dependencies.renderMarkdown(item.content),
										code: null
									}))
							);
							renderedItems.push(...(annotationsByCategory.get(id) ?? []));
							return {
								title: localized(title, lang),
								points,
								maxPoints,
								ratingTitle: rating ? localized(rating.title, lang) : null,
								ratingDescriptor: rating ? localized(rating.descriptor, lang) : null,
								groups: assessmentFeedbackGroups(renderedItems, lang),
								commentHtml: await this.renderOptional(comment)
							};
						}
					)
				),
				uncategorized: assessmentFeedbackGroups(annotationsByCategory.get(null) ?? [], lang),
				total: {
					heading: assessmentFeedbackTotalHeading(lang),
					points: assessment.totalPoints,
					maxPoints: assessment.maxPoints
				}
			}
		};
	}

	private tone(value: string): AnnotationTone {
		return isAnnotationTone(value) ? value : 'note';
	}

	private async renderOptional(markdown: string): Promise<SanitizedHtml> {
		return await this.dependencies.renderMarkdown(markdown);
	}
}

const feedbackPageService = new FeedbackPageService({
	loadStudentFeedback,
	loadStudents: loadCourseStudents,
	loadDocuments: listDocuments,
	renderMarkdown: (markdown) => renderStaticMarkdown(markdown, 'light-dark')
});

export async function loadFeedbackPage(input: FeedbackPageRequest) {
	return await feedbackPageService.load({ ...input, ctx: requestContext() });
}

export async function loadStudentAssessmentDetail(courseId: number, assessmentRef: string) {
	const assessment = await loadStudentAssessment(requestContext(), courseId, assessmentRef);
	return await feedbackPageService.renderAssessment(assessment);
}
