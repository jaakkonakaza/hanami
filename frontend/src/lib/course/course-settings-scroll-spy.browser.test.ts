import { afterEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import CourseSettingsScrollSpyTestHost from './course-settings-scroll-spy-test-host.svelte';

function region(): HTMLElement {
	const node = document.querySelector<HTMLElement>('[data-scroll-region]');
	if (!node) throw new Error('Missing scroll region');
	return node;
}

function scrollTo(progress: number) {
	const scroller = region();
	scroller.scrollTop = (scroller.scrollHeight - scroller.clientHeight) * progress;
	scroller.dispatchEvent(new Event('scroll', { bubbles: false }));
}

afterEach(() => {
	const node = document.querySelector<HTMLElement>('[data-scroll-region]');
	if (node) node.scrollTop = 0;
});

test('highlights General at the start of the page', async () => {
	await render(CourseSettingsScrollSpyTestHost);

	await vi.waitFor(() =>
		expect(page.getByTestId('active-section').element()).toHaveTextContent('settings-general')
	);
});

test('highlights Integration before reaching the end of the page', async () => {
	await render(CourseSettingsScrollSpyTestHost);
	scrollTo(0.9);

	await vi.waitFor(() =>
		expect(page.getByTestId('active-section').element()).toHaveTextContent('settings-integration')
	);
});

test('highlights Delete course at the end of the page', async () => {
	await render(CourseSettingsScrollSpyTestHost);
	scrollTo(1);

	await vi.waitFor(() =>
		expect(page.getByTestId('active-section').element()).toHaveTextContent('settings-deletion')
	);
});
