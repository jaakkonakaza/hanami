import { describe, expect, it } from 'vitest';
import { render } from 'svelte/server';
import AppErrorPage from './AppErrorPage.svelte';

describe('AppErrorPage SSR', () => {
	it('renders the branded recovery actions and hides generic server copy', () => {
		const { body } = render(AppErrorPage, {
			props: {
				status: 500,
				heading: 'Something went wrong',
				message: 'Internal Error',
				fallbackMessage: 'The page could not be loaded.',
				backHref: '/',
				backLabel: 'Back to courses',
				requestId: 'request-123'
			}
		});

		expect(body).toContain('Something went wrong');
		expect(body).toContain('The page could not be loaded.');
		expect(body).not.toContain('Internal Error');
		expect(body).toContain('Back to courses');
		expect(body).toContain('Try again');
		expect(body.match(/Try again/g)).toHaveLength(1);
		expect(body).toContain('Request request-123');
		expect(body).not.toContain('alt="Hanami"');
	});

	it('omits retry for a missing page', () => {
		const { body } = render(AppErrorPage, {
			props: {
				status: 404,
				heading: 'Page not found',
				fallbackMessage: 'The page may have moved.',
				backHref: '/',
				backLabel: 'Back to courses'
			}
		});

		expect(body).not.toContain('Try again');
	});

	it('uses a main landmark only when requested by a standalone boundary', () => {
		const props = {
			status: 404,
			heading: 'Page not found',
			fallbackMessage: 'The page may have moved.',
			backHref: '/',
			backLabel: 'Back to courses'
		};
		const embedded = render(AppErrorPage, { props });
		const standalone = render(AppErrorPage, { props: { ...props, element: 'main' as const } });

		expect(embedded.body).toContain('<div class="relative isolate');
		expect(embedded.body).not.toContain('<main');
		expect(embedded.body).toContain('<h2 class="text-');
		expect(embedded.body).not.toContain('<h1');
		expect(embedded.body).toContain('min-h-full');
		expect(standalone.body).toContain('<main class="relative isolate');
		expect(standalone.body).toContain('<h1 class="text-');
		expect(standalone.body).toContain('min-h-svh');
		expect(standalone.body).not.toContain('min-h-full');
		expect(standalone.body).toContain('border-r border-primary-200-800');
	});
});
