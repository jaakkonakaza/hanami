import { redirect } from '@sveltejs/kit';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { loadExistingReviewPage } from '$lib/review/server/review-page.server';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { testCookies, testFetch } from '$lib/server/test-fixtures';
import { load } from './+page.server';
import { reviewCourse, reviewPageData } from './test-fixtures';

vi.mock(import('$lib/review/server/review-page.server'), () => ({
	loadExistingReviewPage: vi.fn()
}));

const loadReview = vi.mocked(loadExistingReviewPage);
type RouteEvent = Parameters<typeof load>[0];
const loadedPage = reviewPageData();
const parentData: Awaited<ReturnType<RouteEvent['parent']>> = {
	signin: loadedPage.signin,
	aplusUrl: loadedPage.aplusUrl ?? 'https://aplus.example',
	preferences: EMPTY_USER_PREFERENCES,
	viewport: 'wide' as const,
	me: loadedPage.me,
	isMac: loadedPage.isMac,
	docsUrl: loadedPage.docsUrl,
	ltiError: loadedPage.ltiError,
	ltiRequestId: loadedPage.ltiRequestId,
	course: loadedPage.course,
	navbarBack: { href: '/test-course', label: 'Test Course' }
};
const span: RouteEvent['tracing']['root'] = {
	spanContext: () => ({
		traceId: '00000000000000000000000000000000',
		spanId: '0000000000000000',
		traceFlags: 0
	}),
	setAttribute: () => span,
	setAttributes: () => span,
	addEvent: () => span,
	addLink: () => span,
	addLinks: () => span,
	setStatus: () => span,
	updateName: () => span,
	end: vi.fn(),
	isRecording: () => false,
	recordException: () => span
};

function event(
	documentId: string,
	parent: RouteEvent['parent'] = vi.fn(async () => parentData)
): RouteEvent {
	const url = new URL(`http://localhost/test-course/feedbacks/${documentId}`);
	return {
		cookies: testCookies(),
		depends: vi.fn(),
		fetch: testFetch(async () => Response.json({})),
		getClientAddress: () => '127.0.0.1',
		isDataRequest: false,
		isRemoteRequest: false,
		isSubRequest: false,
		locals: { me: null, userPreferences: null },
		params: { courseCode: 'test-course', documentId },
		parent,
		platform: undefined,
		request: new Request(url),
		route: { id: '/[courseCode=courseCode]/feedbacks/[documentId]' },
		setHeaders: vi.fn(),
		tracing: { enabled: false, root: span, current: span },
		untrack: (callback) => callback(),
		url
	};
}

describe('feedback document route', () => {
	beforeEach(() => {
		loadReview.mockReset();
	});

	it('returns the feedback 404 before authentication for a malformed id', async () => {
		const parent = vi.fn(async () => parentData);

		await expect(load(event('not-an-id', parent))).rejects.toMatchObject({
			status: 404,
			body: { message: 'Document not found' }
		});
		expect(parent).not.toHaveBeenCalled();
		expect(loadReview).not.toHaveBeenCalled();
	});

	it('returns the feedback 404 for a valid id that does not exist', async () => {
		loadReview.mockResolvedValue({ kind: 'not_found' });

		await expect(load(event('Ab3dEf6hIj9K'))).rejects.toMatchObject({
			status: 404,
			body: { message: 'Document not found' }
		});
	});

	it('renders an existing feedback document and registers its load dependency', async () => {
		const data = reviewPageData({ course: reviewCourse(42), studentId: '7' });
		loadReview.mockResolvedValue({
			kind: 'loaded',
			data
		});
		const routeEvent = event('Ab3dEf6hIj9K');

		await expect(load(routeEvent)).resolves.toBe(data);
		expect(routeEvent.depends).toHaveBeenCalledWith(expect.stringContaining('42'));
	});

	it('preserves the signed-out LTI boundary for valid protected resources', async () => {
		const parent = vi.fn(async () => {
			redirect(303, '/auth/lti');
		});

		await expect(load(event('Ab3dEf6hIj9K', parent))).rejects.toMatchObject({
			status: 303,
			location: '/auth/lti'
		});
		expect(loadReview).not.toHaveBeenCalled();
	});
});
