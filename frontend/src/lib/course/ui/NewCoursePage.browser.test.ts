import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import type { NewCourseDraftServices } from '../model/new-course-draft-state.svelte';
import NewCoursePageBrowserHarness from './NewCoursePageBrowserHarness.svelte';

const services: NewCourseDraftServices = {
	getDraftContext: vi.fn(async () => ({ tags: [], ltiLoginUrl: null })),
	getSettings: vi.fn(),
	getGradersCsv: vi.fn(),
	getProfiles: vi.fn(),
	resolveProfile: vi.fn(),
	createConfiguration: vi.fn()
};

test('selects a course before showing the settings workspace and resizable editor', async () => {
	await page.viewport(1280, 800);
	await render(NewCoursePageBrowserHarness, {
		props: {
			discovery: [
				{
					id: 41,
					name: 'Programming 2026',
					code: 'CS-A1110',
					htmlUrl: 'https://plus.example.test/courses/41',
					configured: false
				},
				{
					id: 42,
					name: 'Data Structures 2026',
					code: 'CS-A1140',
					htmlUrl: 'https://plus.example.test/courses/42',
					configured: false
				}
			],
			configuredCourses: [],
			services
		}
	});

	await expect.element(page.getByText('JSON', { exact: true })).not.toBeInTheDocument();
	await expect.element(page.getByText('Graders CSV', { exact: true })).not.toBeInTheDocument();
	await expect.element(page.getByRole('textbox', { name: 'Display name' })).not.toBeInTheDocument();

	await page.getByRole('button', { name: /Programming 2026/ }).click();
	await expect
		.element(page.getByRole('textbox', { name: 'Display name' }))
		.toHaveValue('Programming 2026');
	await expect.element(page.getByRole('button', { name: 'General' })).toBeInTheDocument();
	await expect
		.element(page.getByRole('button', { name: /Data Structures 2026/ }))
		.not.toBeInTheDocument();

	await page.getByRole('button', { name: 'Code editor' }).click();
	await expect.element(page.getByText('JSON', { exact: true })).toBeInTheDocument();
	await expect.element(page.getByText('Graders CSV', { exact: true })).toBeInTheDocument();
	await expect.element(page.getByTestId('new-course-page')).not.toHaveClass(/py-/);
	const divider = page.getByRole('separator', { name: /Code editor/ });
	await expect.element(divider).toBeInTheDocument();
	const dividerElement = divider.element();
	const initialSize = dividerElement.getAttribute('aria-valuenow');
	dividerElement.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
	await vi.waitFor(() =>
		expect(dividerElement.getAttribute('aria-valuenow')).not.toBe(initialSize)
	);
});

test('applies unsaved grader CSV before creating the course', async () => {
	await page.viewport(1280, 800);
	const createConfiguration = vi.fn(async () => ({ ok: false as const, error: 'stop' }));
	const resolveProfile = vi.fn(async () => ({
		userId: 7,
		username: 'grader',
		fullName: 'Course Grader',
		role: 'ASSISTANT' as const,
		languages: [],
		feedbackTags: [],
		gradingTags: []
	}));
	await render(NewCoursePageBrowserHarness, {
		props: {
			discovery: [
				{
					id: 41,
					name: 'Programming 2026',
					code: 'CS-A1110',
					htmlUrl: 'https://plus.example.test/courses/41',
					configured: false
				}
			],
			configuredCourses: [],
			services: {
				...services,
				resolveProfile,
				createConfiguration
			}
		}
	});

	await page.getByRole('button', { name: /Programming 2026/ }).click();
	await page.getByRole('button', { name: 'Code editor' }).click();
	await page.getByText('Graders CSV', { exact: true }).click();
	const editor = page.getByRole('textbox', { name: 'Import or export graders' });
	await editor.fill('email;languages;feedbackTags;gradingTags\ngrader@example.test;en;;\n');
	await page.getByRole('button', { name: 'Create', exact: true }).click();

	await vi.waitFor(() => {
		expect(resolveProfile).toHaveBeenCalledWith({
			courseId: 41,
			email: 'grader@example.test'
		});
		expect(createConfiguration).toHaveBeenCalledWith(
			expect.objectContaining({
				graders: [{ userId: 7, languages: ['en'], feedbackTags: [], gradingTags: [] }]
			})
		);
	});
});

test('uses an animated single editor pane on narrow screens and restores the form', async () => {
	await page.viewport(390, 844);
	await render(NewCoursePageBrowserHarness, {
		props: {
			discovery: [
				{
					id: 41,
					name: 'Programming 2026',
					code: 'CS-A1110',
					htmlUrl: 'https://plus.example.test/courses/41',
					configured: false
				}
			],
			configuredCourses: [],
			services
		}
	});

	await page.getByRole('button', { name: /Programming 2026/ }).click();
	const toggle = page.getByRole('button', { name: 'Code editor' });
	await toggle.click();
	await expect.element(page.getByText('JSON', { exact: true })).toBeInTheDocument();
	await expect
		.element(page.getByRole('separator', { name: /Code editor/ }))
		.not.toBeInTheDocument();

	await page.getByRole('button', { name: 'Close' }).click();
	await expect.element(page.getByRole('textbox', { name: 'Display name' })).toBeInTheDocument();
	await expect.element(toggle).toHaveFocus();
});
