import { afterEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import RubricScrollSpyTestHost from './rubric-scroll-spy-test-host.svelte';
import { scrollSpyProgressiveBoundary } from '$lib/utils/scroll-spy';
import { scrollViewportRect } from '$lib/utils/scroll';
import { categoryNearestBoundary } from './rubric-scroll-spy';

function region(): HTMLElement {
	const node = document.querySelector<HTMLElement>('[data-scroll-region]');
	if (!node) throw new Error('Missing scroll region');
	return node;
}

function scrollRoot(): HTMLElement {
	const node = document.querySelector<HTMLElement>('[data-testid="scroll-root"]');
	if (!node) throw new Error('Missing scroll root');
	return node;
}

function expectedCategory(): string | null {
	const scroller = region();
	const viewport = scrollViewportRect(scrollRoot());
	return categoryNearestBoundary(
		[...document.querySelectorAll<HTMLElement>('[data-category-id]')].map((category) => {
			const anchor =
				category.querySelector<HTMLElement>('[data-rubric-category-trigger]') ?? category;
			const rect = anchor.getBoundingClientRect();
			return {
				id: category.dataset.categoryId ?? '',
				top: rect.top,
				bottom: rect.bottom
			};
		}),
		scrollSpyProgressiveBoundary(
			viewport,
			scroller.scrollTop,
			scroller.scrollHeight,
			scroller.clientHeight
		)
	);
}

async function scrollToTrackedCategory(expectedId: string) {
	const scroller = region();
	const maximumScroll = scroller.scrollHeight - scroller.clientHeight;
	let matchingScrollTop: number | null = null;
	for (let step = 0; step <= 100; step += 1) {
		scroller.scrollTop = (maximumScroll * step) / 100;
		if (expectedCategory() === expectedId) {
			matchingScrollTop = scroller.scrollTop;
			break;
		}
	}
	if (matchingScrollTop === null) throw new Error(`No scroll position activates ${expectedId}`);
	scroller.scrollTop = matchingScrollTop;
	scroller.dispatchEvent(new Event('scroll', { bubbles: false }));
	await vi.waitFor(() =>
		expect(page.getByTestId('active-category').element()).toHaveTextContent(expectedId)
	);
}

afterEach(() => {
	const node = document.querySelector<HTMLElement>('[data-scroll-region]');
	if (node) node.scrollTop = 0;
});

test('tracks document scrolling without moving focus', async () => {
	await render(RubricScrollSpyTestHost);
	const focusAnchor = page.getByRole('button', { name: 'Focus anchor' });
	await focusAnchor.click();

	await scrollToTrackedCategory('second');
	expect(document.activeElement).toBe(focusAnchor.element());

	await scrollToTrackedCategory('third');
	expect(document.activeElement).toBe(focusAnchor.element());
});

test('keeps a programmatic target active until smooth scrolling settles', async () => {
	await render(RubricScrollSpyTestHost);
	await page.getByRole('button', { name: 'Jump to third' }).click();

	await expect.element(page.getByTestId('active-category')).toHaveTextContent('third');
	await vi.waitFor(() => {
		const third = document.querySelector<HTMLElement>('[data-category-id="third"]');
		expect(Math.abs((third?.getBoundingClientRect().top ?? 0) - 80)).toBeLessThan(2);
	});
	await expect.element(page.getByTestId('active-category')).toHaveTextContent('third');
});

test('keeps a short final target active after smooth scrolling settles', async () => {
	await render(RubricScrollSpyTestHost);
	await page.getByRole('button', { name: 'Jump to fourth' }).click();

	await vi.waitFor(() => {
		const fourth = document.querySelector<HTMLElement>('[data-category-id="fourth"]');
		expect(fourth?.getBoundingClientRect().bottom).toBeLessThanOrEqual(window.innerHeight + 1);
	});
	await vi.waitFor(() =>
		expect(page.getByTestId('locked-category').element().textContent).toBe('')
	);
	await expect.element(page.getByTestId('active-category')).toHaveTextContent('fourth');
});

test('selects the final category when the scroll region reaches the end', async () => {
	await render(RubricScrollSpyTestHost);
	const scroller = region();
	scroller.scrollTop = scroller.scrollHeight;
	scroller.dispatchEvent(new Event('scroll', { bubbles: false }));

	await vi.waitFor(() =>
		expect(page.getByTestId('active-category').element()).toHaveTextContent('fourth')
	);
});

test('resumes normal tracking when the user scrolls after programmatic navigation', async () => {
	await render(RubricScrollSpyTestHost);
	await page.getByRole('button', { name: 'Jump to fourth' }).click();
	await vi.waitFor(() =>
		expect(page.getByTestId('locked-category').element().textContent).toBe('')
	);
	await expect.element(page.getByTestId('active-category')).toHaveTextContent('fourth');

	await scrollToTrackedCategory('third');
	await expect.element(page.getByTestId('active-category')).toHaveTextContent('third');
});

test('re-evaluates the nearest category after removal', async () => {
	await render(RubricScrollSpyTestHost);
	await scrollToTrackedCategory('second');
	await page.getByRole('button', { name: 'Remove second' }).click();

	await vi.waitFor(() =>
		expect(document.querySelector('[data-category-id="second"]')).not.toBeInTheDocument()
	);
	const expected = expectedCategory();
	expect(expected).not.toBe('second');
	await vi.waitFor(() =>
		expect(page.getByTestId('active-category').element()).toHaveTextContent(expected ?? '')
	);
});
