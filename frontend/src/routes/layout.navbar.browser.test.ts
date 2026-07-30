import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import RootNavbarTestHarness from './RootNavbarTestHarness.svelte';

const { appPage } = vi.hoisted(() => ({
	appPage: {
		data: {} as Record<string, unknown>,
		error: null,
		form: null,
		params: { courseCode: 'test-course' },
		route: { id: '/[courseCode=courseCode]/grading/submissions' },
		state: {},
		status: 200,
		url: new URL('https://hanami.example/test-course/grading/submissions')
	} as typeof import('$app/state').page
}));

vi.mock(import('$app/navigation'), async (importOriginal) => ({
	...(await importOriginal()),
	afterNavigate: vi.fn(),
	goto: vi.fn()
}));

vi.mock(import('$app/state'), () => ({
	navigating: {
		complete: null,
		delta: null,
		from: null,
		to: null,
		type: null,
		willUnload: null
	},
	page: appPage
}));

const course = {
	id: 1,
	slug: 'test-course',
	name: 'A deliberately long course title',
	languages: ['en'],
	highlightLanguages: ['typescript'],
	role: 'TEACHER',
	available: true
};
const navbarBack = {
	href: '/test-course',
	mobileHref: '/test-course',
	label: course.name
};

function header(): HTMLElement {
	const element = document.querySelector<HTMLElement>('[data-app-navbar]');
	expect(element).not.toBeNull();
	return element!;
}

function expectNoHorizontalClipping(element: HTMLElement): void {
	expect(element.scrollWidth).toBeLessThanOrEqual(element.clientWidth);
}

test('reserves the mobile title for streamed submission controls before hydration', async () => {
	await page.viewport(390, 844);
	appPage.data = {
		course,
		navbarBack,
		workspaceNavbar: {
			kind: 'grading-submissions',
			slug: course.slug,
			exerciseId: null,
			options: [],
			readyCount: null,
			autoAssignDisabled: true,
			sendDisabled: true,
			sendingAll: false,
			readOnly: false
		}
	};

	const view = await render(RootNavbarTestHarness, { kind: 'grading-submissions' });
	await expect.element(page.getByRole('banner')).toBeVisible();
	expect(header().querySelector('[data-mobile-course-title]')).toBeNull();
	expectNoHorizontalClipping(header());

	await page.getByRole('button', { name: 'Connect navbar controller' }).click();
	await expect.element(page.getByRole('combobox', { name: 'Assignment' })).toBeVisible();
	expect(header().querySelector('[data-mobile-course-title]')).toBeNull();
	expectNoHorizontalClipping(header());

	await view.unmount();
});

test('tracks shallow staff selection in the root-owned mobile title', async () => {
	await page.viewport(390, 844);
	appPage.data = {
		course,
		navbarBack,
		workspaceNavbar: {
			kind: 'staff-feedback',
			selectedStudentId: null
		}
	};

	const view = await render(RootNavbarTestHarness, { kind: 'staff-feedback' });
	await expect.element(page.getByRole('banner')).toBeVisible();
	expect(header().querySelector('[data-mobile-course-title]')).not.toBeNull();

	await page.getByRole('button', { name: 'Connect navbar controller' }).click();
	await page.getByRole('button', { name: 'Select streamed student' }).click();
	await expect.element(page.getByRole('button', { name: 'Clear' })).toBeVisible();
	expect(header().querySelector('[data-mobile-course-title]')).toBeNull();
	expectNoHorizontalClipping(header());

	await page.getByRole('button', { name: 'Clear' }).click();
	await expect
		.poll(() => header().querySelector('[data-mobile-course-title]')?.textContent)
		.toBe(course.name);
	expectNoHorizontalClipping(header());

	await view.unmount();
});

test('keeps review chrome compact through intermediate widths', async () => {
	await page.viewport(809, 863);
	appPage.data = {
		course,
		navbarBack,
		workspaceNavbar: {
			kind: 'review',
			studentId: '81',
			studentName: 'Student 081',
			feedbacksBase: '/test-course/feedbacks',
			documents: [],
			currentDocument: {
				id: 'review-1',
				title: 'Fixture feedback',
				sharedWithStudent: true,
				updatedAtMillis: null
			},
			hasMoreDocuments: false,
			documentsLoading: false,
			documentsLoadError: false,
			canUndo: true,
			canRedo: false
		}
	};

	const view = await render(RootNavbarTestHarness, { kind: 'review' });
	await expect.element(page.getByRole('banner')).toBeVisible();

	const compactBack = header().querySelector<HTMLElement>('[data-navbar-back]');
	const home = header().querySelector<HTMLElement>('[data-navbar-home]');
	const courseCrumb = header().querySelector<HTMLElement>('[data-navbar-course]');
	const reviewActions = header().querySelector<HTMLElement>('[data-review-navbar="actions"]');
	const mobileTitle = header().querySelector<HTMLElement>('[data-review-navbar="mobile-title"]');
	expect(compactBack).not.toBeNull();
	expect(home).not.toBeNull();
	expect(courseCrumb).not.toBeNull();
	expect(reviewActions).not.toBeNull();
	expect(mobileTitle).not.toBeNull();
	expect(getComputedStyle(compactBack!).display).not.toBe('none');
	expect(getComputedStyle(home!).display).toBe('none');
	expect(getComputedStyle(courseCrumb!).display).toBe('none');
	expect(getComputedStyle(reviewActions!).display).toBe('none');
	expect(mobileTitle!.textContent).toContain('Student 081');

	const undo = page.getByRole('button', { name: 'Undo' }).element();
	expect(getComputedStyle(undo).display).toBe('flex');
	const undoIcon = undo.querySelector('svg');
	expect(undoIcon).not.toBeNull();
	const undoRect = undo.getBoundingClientRect();
	const iconRect = undoIcon!.getBoundingClientRect();
	expect(
		Math.abs(undoRect.left + undoRect.width / 2 - (iconRect.left + iconRect.width / 2))
	).toBeLessThanOrEqual(0.5);
	expect(
		Math.abs(undoRect.top + undoRect.height / 2 - (iconRect.top + iconRect.height / 2))
	).toBeLessThanOrEqual(0.5);
	expectNoHorizontalClipping(header());

	await page.viewport(1024, 863);
	expect(getComputedStyle(compactBack!).display).toBe('none');
	expect(getComputedStyle(home!).display).not.toBe('none');
	expect(getComputedStyle(courseCrumb!).display).not.toBe('none');
	expect(getComputedStyle(reviewActions!).display).toBe('flex');

	await view.unmount();
});
