import { render } from 'svelte/server';
import AssessmentFeedback from '../PortableAssessmentFeedback.svelte';
import type { AssessmentDraft, StoredAssessment } from '../assessment-schema';
import type { Rubric } from '../rubric-model';
import { assessmentFeedbackView } from './assessment-feedback-view.server';
import { serverSanitizedHtml, type SanitizedHtml } from '$lib/html/sanitized-html';
import type { StaticHtmlColorScheme } from '$lib/server/static-markdown';

export async function renderAssessmentFeedback(
	rubric: Rubric,
	assessment: AssessmentDraft | StoredAssessment,
	lang: string,
	colorScheme: StaticHtmlColorScheme
): Promise<SanitizedHtml> {
	return serverSanitizedHtml(
		render(AssessmentFeedback, {
			props: {
				view: await assessmentFeedbackView(rubric, assessment, lang, colorScheme)
			}
		}).body.replace(/<!--[\s\S]*?-->/g, '')
	);
}
