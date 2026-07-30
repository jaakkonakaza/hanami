import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';
import AssessmentFeedbackTestHarness from './AssessmentFeedbackTestHarness.svelte';
import type { AssessmentFeedbackView } from './assessment-feedback';

const view: AssessmentFeedbackView = {
	numberLocale: 'en',
	unratedLabel: 'Not rated',
	generalFeedbackHtml: serverSanitizedHtml(''),
	categories: [
		{
			title: 'Correctness',
			points: 4,
			maxPoints: 5,
			commentHtml: serverSanitizedHtml(''),
			groups: [
				{
					tone: 'note',
					heading: null,
					items: [
						{
							id: 'feedback-note',
							tone: 'note',
							contentHtml: serverSanitizedHtml(
								'<p>Read the <a href="https://example.com/details">details</a>.</p>'
							),
							code: {
								filename: 'main.py',
								line: 4,
								block: {
									lines: [
										{
											line: 4,
											tokens: [
												{
													text: 'return result',
													color: null,
													colorDark: null,
													highlighted: true
												}
											]
										}
									]
								}
							}
						}
					]
				}
			]
		}
	],
	uncategorized: [],
	total: null
};

test('renders ordinary feedback content without a no-op source button when the rail is off', async () => {
	await render(AssessmentFeedbackTestHarness, { props: { view } });

	await expect.element(page.getByText('return result')).toBeInTheDocument();
	await expect.element(page.getByRole('link', { name: 'details' })).toBeInTheDocument();
	expect(document.querySelector('[data-assessment-feedback] button')).toBeNull();
});

test('uses a separate source button when the rail is enabled', async () => {
	await page.viewport(1280, 800);
	await render(AssessmentFeedbackTestHarness, { props: { view, commentRail: true } });

	const sourceButton = document.querySelector<HTMLButtonElement>(
		'[data-assessment-feedback] button'
	);
	expect(sourceButton).not.toBeNull();
	expect(sourceButton).toHaveAccessibleName(/main\.py:4/);
	expect(sourceButton?.querySelector('a')).toBeNull();
	sourceButton?.click();

	await expect.element(page.getByRole('link', { name: 'details' })).toBeInTheDocument();
	expect(document.querySelector('[data-annotation-rail-entry="feedback-note"]')).not.toBeNull();
});

test('does not render an empty rail for text-only feedback', async () => {
	await page.viewport(1280, 800);
	await render(AssessmentFeedbackTestHarness, {
		props: {
			view: {
				...view,
				categories: [],
				uncategorized: [
					{
						tone: 'note',
						heading: null,
						items: [
							{
								id: 'text-note',
								tone: 'note',
								contentHtml: serverSanitizedHtml('<p>Text only</p>'),
								code: null
							}
						]
					}
				]
			},
			commentRail: true
		}
	});

	await expect.element(page.getByText('Text only')).toBeInTheDocument();
	expect(document.querySelector('aside')).toBeNull();
});
