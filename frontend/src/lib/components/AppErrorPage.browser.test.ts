import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import AppErrorPage from './AppErrorPage.svelte';

function resolveColor(value: string): string {
	const probe = document.createElement('span');
	probe.style.color = value;
	document.body.append(probe);
	const color = getComputedStyle(probe).color;
	probe.remove();
	return color;
}

test('centers a standalone error and uses a primary divider in its status strip', async () => {
	await page.viewport(1168, 884);
	await render(AppErrorPage, {
		props: {
			status: 500,
			heading: 'Something went wrong',
			fallbackMessage: 'The page could not be loaded.',
			backHref: '/',
			backLabel: 'Back to courses',
			element: 'main'
		}
	});

	const root = document.querySelector('main')!;
	const layout = root.firstElementChild as HTMLElement;
	const rootRect = root.getBoundingClientRect();
	const layoutRect = layout.getBoundingClientRect();
	expect(rootRect.height).toBeCloseTo(innerHeight, 0);
	expect(layoutRect.top + layoutRect.height / 2).toBeCloseTo(innerHeight / 2, 0);

	const statusCell = [...root.querySelectorAll<HTMLElement>('[aria-hidden="true"]')].find(
		(element) => element.textContent?.trim() === '500'
	)!;
	expect(getComputedStyle(statusCell).borderRightColor).toBe(
		resolveColor('var(--color-primary-200)')
	);
});
