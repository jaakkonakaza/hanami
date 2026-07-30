import { beforeEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import { loadCourseCatalogPage } from '$lib/course/course-catalog.remote';
import type { CourseCatalogChunk } from '$lib/course/model/course-catalog-page';
import { m } from '$lib/paraglide/messages';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import type { PageData } from './$types';
import HomePageTestHarness from './HomePageTestHarness.svelte';

vi.mock(import('$lib/course/course-catalog.remote'), () => ({
	loadCourseCatalogPage: vi.fn()
}));

const loadCourseCatalogPageMock = vi.mocked(loadCourseCatalogPage);

function homeData(overrides: Partial<PageData> = {}): PageData {
	return {
		signin: false,
		aplusUrl: '',
		preferences: EMPTY_USER_PREFERENCES,
		me: null,
		isMac: false,
		docsUrl: '',
		ltiError: null,
		ltiRequestId: undefined,
		viewport: 'wide',
		courses: [],
		discovery: [],
		configuredCourses: [],
		cursors: { public: null, owned: null, discovery: null },
		signedIn: true,
		site: { github: '', docs: '', license: '', version: '' },
		...overrides
	};
}

function deferred<T>() {
	let resolve!: (value: T) => void;
	const promise = new Promise<T>((complete) => {
		resolve = complete;
	});
	return { promise, resolve };
}

beforeEach(() => {
	loadCourseCatalogPageMock.mockReset();
});

test('arrow keys move focus through courses and the add-course action', async () => {
	await render(HomePageTestHarness, {
		props: {
			data: homeData({
				courses: [
					{ id: 1, slug: 'first', name: 'First course', role: 'TEACHER', available: true },
					{ id: 2, slug: 'second', name: 'Second course', role: 'TEACHER', available: true }
				],
				discovery: [
					{
						id: 3,
						name: 'Course to configure',
						code: 'NEW',
						htmlUrl: null,
						configured: false
					}
				],
				configuredCourses: []
			})
		}
	});

	const firstCourse = page.getByRole('link', { name: 'First course' }).element();
	const secondCourse = page.getByRole('link', { name: 'Second course' }).element();
	const addCourse = page.getByRole('button', { name: 'Add course' }).element();

	document.body.focus();
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(firstCourse);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(secondCourse);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(addCourse);
	await userEvent.keyboard('{ArrowUp}');
	expect(document.activeElement).toBe(secondCourse);
});

test('reconciles locally paginated courses when route data refreshes', async () => {
	loadCourseCatalogPageMock.mockResolvedValue({
		aplusUrl: null,
		courses: [{ id: 2, slug: 'loaded', name: 'Loaded course', role: 'TEACHER', available: true }],
		discovery: [],
		configuredCourses: [],
		cursors: { public: null, owned: null, discovery: null },
		signedIn: true
	});
	const view = await render(HomePageTestHarness, {
		props: {
			data: homeData({
				courses: [
					{ id: 1, slug: 'initial', name: 'Initial course', role: 'TEACHER', available: true }
				],
				cursors: { public: '1', owned: null, discovery: null }
			})
		}
	});

	await userEvent.click(page.getByRole('button', { name: m.home_courses_load_more() }));
	await expect.element(page.getByRole('link', { name: 'Loaded course' })).toBeVisible();

	await view.rerender({
		data: homeData({
			courses: [{ id: 3, slug: 'fresh', name: 'Fresh course', role: 'TEACHER', available: true }]
		})
	});

	await expect.element(page.getByRole('link', { name: 'Fresh course' })).toBeVisible();
	await expect.element(page.getByRole('link', { name: 'Loaded course' })).not.toBeInTheDocument();
});

test('discards a stale catalog request after route data refreshes', async () => {
	const pending = deferred<CourseCatalogChunk & { aplusUrl: string | null }>();
	loadCourseCatalogPageMock.mockReturnValue(
		pending.promise as ReturnType<typeof loadCourseCatalogPage>
	);
	const view = await render(HomePageTestHarness, {
		props: {
			data: homeData({
				courses: [
					{ id: 1, slug: 'initial', name: 'Initial course', role: 'TEACHER', available: true }
				],
				cursors: { public: '1', owned: null, discovery: null }
			})
		}
	});

	await userEvent.click(page.getByRole('button', { name: m.home_courses_load_more() }));
	expect(loadCourseCatalogPageMock).toHaveBeenCalledOnce();
	await view.rerender({
		data: homeData({
			courses: [{ id: 3, slug: 'fresh', name: 'Fresh course', role: 'TEACHER', available: true }]
		})
	});
	pending.resolve({
		aplusUrl: null,
		courses: [{ id: 2, slug: 'stale', name: 'Stale course', role: 'TEACHER', available: true }],
		discovery: [],
		configuredCourses: [],
		cursors: { public: null, owned: null, discovery: null },
		signedIn: true
	});
	await pending.promise;

	await expect.element(page.getByRole('link', { name: 'Fresh course' })).toBeVisible();
	await expect.element(page.getByRole('link', { name: 'Stale course' })).not.toBeInTheDocument();
});
