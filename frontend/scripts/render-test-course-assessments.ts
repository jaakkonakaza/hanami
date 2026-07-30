import { readFile, writeFile } from 'node:fs/promises';
import { createTestCourseRendererServer } from './test-course-renderer-server';

function argument(name: string): string {
	const index = process.argv.indexOf(name);
	if (index < 0 || !process.argv[index + 1]) throw new Error(`Missing ${name}`);
	return process.argv[index + 1];
}

type AssessmentPlanEntry = {
	alias: string;
	studentId: number;
	assessmentPath: string;
	assessmentRevision: string;
	expectedPoints: number;
	expectedMaximum: number;
	rubric: Record<string, unknown>;
	assessment: Record<string, unknown>;
	feedbackLanguage: string;
};

const plan: AssessmentPlanEntry[] = JSON.parse(await readFile(argument('--plan'), 'utf8'));
const output = argument('--output');
const vite = await createTestCourseRendererServer('assessments');

try {
	const { renderAssessmentFeedback } = (await vite.ssrLoadModule(
		'/src/lib/grading/server/assessment-feedback-renderer.server.ts'
	)) as {
		renderAssessmentFeedback: (
			rubric: Record<string, unknown>,
			assessment: Record<string, unknown>,
			lang: string,
			colorScheme: 'email'
		) => Promise<string>;
	};
	const rendered = [];
	for (const target of plan) {
		const feedbackHtml = await renderAssessmentFeedback(
			target.rubric,
			target.assessment,
			target.feedbackLanguage,
			'email'
		);
		if (!feedbackHtml.includes('data-assessment-feedback')) {
			throw new Error(`Rendered assessment feedback is incomplete for ${target.alias}`);
		}
		rendered.push({
			alias: target.alias,
			studentId: target.studentId,
			assessmentPath: target.assessmentPath,
			assessmentRevision: target.assessmentRevision,
			expectedPoints: target.expectedPoints,
			expectedMaximum: target.expectedMaximum,
			feedbackHtml
		});
		console.log(`Rendered assessment feedback for ${target.alias}/${target.studentId}`);
	}
	await writeFile(output, JSON.stringify(rendered, null, 2) + '\n');
} finally {
	await vite.close();
}
