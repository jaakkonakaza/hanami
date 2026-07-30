import type { SourceExcerpt, SourceRegion } from '$lib/annotations/annotations';
import { ANNOTATION_TONES } from '$lib/annotations/tone';
import { m } from '$lib/paraglide/messages';
import type { AnnotationTone } from '$lib/annotations/models';
import type { StaticCodeBlock } from '$lib/static-code/model';
import type { SanitizedHtml } from '$lib/html/sanitized-html';
import type { Rubric, RubricAggregation } from '$lib/grading/rubric-model';
import { parseFileKey } from '$lib/submissions/model/file-ref';

export type AssessmentFeedbackItem = {
	id: string;
	tone: AnnotationTone;
	contentHtml: SanitizedHtml;
	code: { filename: string; line: number; block: StaticCodeBlock } | null;
};

export type AssessmentFeedbackGroup = {
	tone: AnnotationTone;
	heading: string | null;
	items: AssessmentFeedbackItem[];
};

type AssessmentFeedbackMessageLocale = 'en' | 'fi';

export type AssessmentFeedbackView = {
	numberLocale: string;
	unratedLabel: string;
	generalFeedbackHtml: SanitizedHtml;
	categories: {
		title: string;
		points: number | null;
		maxPoints: number;
		ratingTitle?: string | null;
		ratingDescriptor?: string | null;
		groups: AssessmentFeedbackGroup[];
		commentHtml: SanitizedHtml;
	}[];
	uncategorized: AssessmentFeedbackGroup[];
	total: { heading: string; points: number; maxPoints: number } | null;
};

type MarkdownRenderer = (markdown: string) => Promise<SanitizedHtml>;
type SourceExcerptRenderer = (
	excerpt: SourceExcerpt,
	region: SourceRegion
) => Promise<StaticCodeBlock | null>;
type FeedbackAnnotation = {
	id: string;
	region: SourceRegion;
	markdown: string;
	tone: AnnotationTone;
	staffOnly?: boolean;
	categoryId?: string;
};

function compareAnnotationPosition(left: FeedbackAnnotation, right: FeedbackAnnotation): number {
	const leftEndLine = left.region.endLine ?? left.region.startLine;
	const rightEndLine = right.region.endLine ?? right.region.startLine;
	return (
		left.region.startLine - right.region.startLine ||
		(left.region.startColumn ?? 1) - (right.region.startColumn ?? 1) ||
		leftEndLine - rightEndLine ||
		(left.region.endColumn ?? Number.MAX_SAFE_INTEGER) -
			(right.region.endColumn ?? Number.MAX_SAFE_INTEGER)
	);
}

function displayFilename(fileKey: string): string {
	try {
		return parseFileKey(fileKey).filename;
	} catch {
		return fileKey.slice(fileKey.lastIndexOf('/') + 1).replace(/@\d+:\d+$/, '');
	}
}

async function annotationCode(
	filename: string,
	annotation: FeedbackAnnotation,
	sourceExcerpts: Record<string, SourceExcerpt>,
	renderSourceExcerpt: SourceExcerptRenderer
) {
	const excerpt = sourceExcerpts[annotation.id];
	if (!excerpt) return null;
	const block = await renderSourceExcerpt(excerpt, annotation.region);
	return block ? { filename, line: annotation.region.startLine, block } : null;
}

export async function renderAnnotationFeedback(
	fileAnnotations: Record<string, FeedbackAnnotation[]>,
	sourceExcerpts: Record<string, SourceExcerpt>,
	renderMarkdown: MarkdownRenderer,
	renderSourceExcerpt: SourceExcerptRenderer
): Promise<Map<string | null, AssessmentFeedbackItem[]>> {
	const byCategory = new Map<string | null, AssessmentFeedbackItem[]>();
	const pending: Promise<{ key: string | null; item: AssessmentFeedbackItem }>[] = [];
	for (const [fileKey, annotations] of Object.entries(fileAnnotations)) {
		for (const annotation of annotations.toSorted(compareAnnotationPosition)) {
			const markdown = annotation.markdown;
			if (markdown.trim() === '' || annotation.staffOnly) continue;
			const key = annotation.categoryId ?? null;
			pending.push(
				Promise.all([
					renderMarkdown(markdown),
					annotationCode(displayFilename(fileKey), annotation, sourceExcerpts, renderSourceExcerpt)
				]).then(([contentHtml, code]) => ({
					key,
					item: {
						id: annotation.id,
						tone: annotation.tone,
						contentHtml,
						code
					}
				}))
			);
		}
	}
	for (const { key, item } of await Promise.all(pending)) {
		const group = byCategory.get(key);
		if (group) group.push(item);
		else byCategory.set(key, [item]);
	}
	return byCategory;
}

function assessmentFeedbackMessageLocale(lang: string): AssessmentFeedbackMessageLocale {
	return lang === 'fi' ? 'fi' : 'en';
}

export function assessmentFeedbackNumberLocale(lang: string): string {
	try {
		return Intl.NumberFormat.supportedLocalesOf(lang)[0] ?? 'en';
	} catch {
		return 'en';
	}
}

export function assessmentFeedbackGroups(
	items: AssessmentFeedbackItem[],
	lang: string
): AssessmentFeedbackGroup[] {
	if (items.length === 0) return [];
	if (items.every((item) => item.tone === 'note')) {
		return [{ tone: 'note', heading: null, items }];
	}
	const locale = assessmentFeedbackMessageLocale(lang);
	const headings: Record<AnnotationTone, string> = {
		good: m.rubric_panel_tone_good({}, { locale }),
		info: m.annotation_tone_information({}, { locale }),
		note: m.rubric_panel_tone_note({}, { locale }),
		improve: m.rubric_panel_tone_improve({}, { locale })
	};
	return ANNOTATION_TONES.flatMap((itemTone) => {
		const matching = items.filter((item) => item.tone === itemTone);
		return matching.length === 0
			? []
			: [{ tone: itemTone, heading: headings[itemTone], items: matching }];
	});
}

export function assessmentFeedbackTotalHeading(lang: string): string {
	return m.grading_feedback_total({}, { locale: assessmentFeedbackMessageLocale(lang) });
}

export function assessmentFeedbackUnratedLabel(lang: string): string {
	return m.grading_category_unrated({}, { locale: assessmentFeedbackMessageLocale(lang) });
}

export function assessmentFeedbackCalculation(
	rubric: Rubric,
	lang: string,
	maxPoints: number,
	totalPoints?: number,
	overridden = false,
	unroundedTotal = totalPoints
): string {
	return assessmentFeedbackCalculationFor(
		rubric.aggregation,
		lang,
		maxPoints,
		totalPoints,
		overridden,
		unroundedTotal
	);
}

export function assessmentFeedbackCalculationFor(
	aggregation: RubricAggregation,
	lang: string,
	maxPoints: number,
	totalPoints?: number,
	overridden = false,
	unroundedTotal = totalPoints
): string {
	const locale = assessmentFeedbackMessageLocale(lang);
	if (totalPoints !== undefined) {
		if (overridden) {
			return m.grading_calculation_override_result(
				{ points: totalPoints, max: maxPoints },
				{ locale }
			);
		}
		const percent =
			maxPoints > 0 ? Math.round(((unroundedTotal ?? totalPoints) / maxPoints) * 1000) / 10 : 0;
		if (aggregation === 'average') {
			return m.grading_calculation_equal_result(
				{ percent, points: totalPoints, max: maxPoints },
				{ locale }
			);
		}
		return m.grading_calculation_sum_result({ points: totalPoints, max: maxPoints }, { locale });
	}
	if (aggregation === 'average')
		return m.grading_calculation_equal({ points: maxPoints }, { locale });
	return m.grading_calculation_sum({}, { locale });
}
