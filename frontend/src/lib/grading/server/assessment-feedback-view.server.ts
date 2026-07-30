import type { Rubric } from '$lib/grading/rubric-model';
import { escapeHtml } from '$lib/utils/html';
import { renderStaticMarkdown } from '$lib/server/static-markdown';
import type { StaticHtmlColorScheme } from '$lib/server/static-markdown';
import {
	assessmentFeedbackGroups,
	assessmentFeedbackNumberLocale,
	assessmentFeedbackTotalHeading,
	assessmentFeedbackUnratedLabel,
	renderAnnotationFeedback,
	type AssessmentFeedbackItem,
	type AssessmentFeedbackView
} from '$lib/grading/assessment-feedback';
import {
	categoryScoreMax,
	gradeTotalMax,
	levelPoints,
	localized,
	scoreRubric
} from '$lib/grading/rubric';
import type { AssessmentDraft, StoredAssessment } from '../assessment-schema';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';
import { renderSourceExcerpt } from '$lib/static-code/source-excerpt.server';

export async function assessmentFeedbackView(
	rubric: Rubric,
	assessment: AssessmentDraft | StoredAssessment,
	lang: string,
	colorScheme: StaticHtmlColorScheme = 'light-dark'
): Promise<AssessmentFeedbackView> {
	const annotationsByCategory = await renderAnnotationFeedback(
		assessment.fileAnnotations,
		assessment.sourceExcerpts,
		(markdown) => renderStaticMarkdown(markdown, colorScheme),
		renderSourceExcerpt
	);
	const score = scoreRubric(
		rubric,
		assessment.selections,
		assessment.fileAnnotations,
		assessment.finalGrade
	);
	const scoreByCategory = new Map(
		score.categories.map((category) => [category.categoryId, category])
	);

	const categories = await Promise.all(
		rubric.categories.map(async (category) => {
			const selection = assessment.selections[category.id];
			const phraseById = new Map(category.phrases.map((phrase) => [phrase.id, phrase]));
			const items: AssessmentFeedbackItem[] = [];
			for (const item of selection?.items ?? []) {
				const phrase = item.phraseId ? phraseById.get(item.phraseId) : undefined;
				const contentHtml = item.content.trim()
					? await renderStaticMarkdown(item.content, colorScheme)
					: phrase
						? serverSanitizedHtml(`<p>${escapeHtml(localized(phrase.text, lang))}</p>`)
						: serverSanitizedHtml('');
				if (contentHtml) items.push({ id: item.id, tone: item.tone, contentHtml, code: null });
			}
			items.push(...(annotationsByCategory.get(category.id) ?? []));
			const level = category.levels?.find((candidate) => candidate.id === selection?.ratingId);
			const column = rubric.columns?.find((candidate) => candidate.id === level?.columnId);
			const storedRating = selection && 'rating' in selection ? selection.rating : null;
			const snapshot =
				storedRating ??
				(level
					? {
							title: column?.title ?? {},
							descriptor: level.descriptor,
							points: levelPoints(rubric, category, level),
							maxPoints: categoryScoreMax(rubric, category)
						}
					: null);
			const categoryScore = scoreByCategory.get(category.id);
			return {
				title: localized(category.title, lang),
				points: categoryScore?.points ?? null,
				maxPoints: categoryScore?.maxPoints ?? category.maxPoints,
				ratingTitle: snapshot ? localized(snapshot.title, lang) : null,
				ratingDescriptor: snapshot ? localized(snapshot.descriptor, lang) : null,
				groups: assessmentFeedbackGroups(items, lang),
				commentHtml: selection?.comment
					? await renderStaticMarkdown(selection.comment, colorScheme)
					: serverSanitizedHtml('')
			};
		})
	);
	return {
		numberLocale: assessmentFeedbackNumberLocale(lang),
		unratedLabel: assessmentFeedbackUnratedLabel(lang),
		generalFeedbackHtml: assessment.generalFeedback
			? await renderStaticMarkdown(assessment.generalFeedback, colorScheme)
			: serverSanitizedHtml(''),
		categories,
		uncategorized: assessmentFeedbackGroups(annotationsByCategory.get(null) ?? [], lang),
		total:
			score.total !== null
				? {
						heading: assessmentFeedbackTotalHeading(lang),
						points: score.total,
						maxPoints: gradeTotalMax(rubric)
					}
				: null
	};
}
