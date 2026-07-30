import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import TableHeaderTestHost from './table-header-test-host.svelte';

test('sorts on click and roves focus across sortable headers', async () => {
	await render(TableHeaderTestHost);

	const student = page.getByRole('button', { name: 'Student' });
	const title = page.getByRole('button', { name: 'Title' });
	const comments = page.getByRole('button', { name: 'Comments' });
	const points = page.getByRole('button', { name: 'Points' });

	await expect.element(title).toHaveAttribute('tabindex', '0');
	await title.click();
	await expect.element(title).toHaveAttribute('tabindex', '0');
	expect(title.element().closest('th')?.getAttribute('aria-sort')).toBe('descending');

	await userEvent.keyboard('{ArrowRight}');
	expect(document.activeElement).toBe(comments.element());
	await userEvent.keyboard('{ArrowRight}');
	expect(document.activeElement).toBe(points.element());
	await userEvent.keyboard('{ArrowRight}');
	expect(document.activeElement).toBe(student.element());
	await userEvent.keyboard('{End}');
	expect(document.activeElement).toBe(points.element());
	await userEvent.keyboard('{Home}');
	expect(document.activeElement).toBe(student.element());

	await comments.click();
	expect(comments.element().closest('th')?.getAttribute('aria-sort')).toBe('descending');
	expect(page.getByRole('button', { name: 'Actions' }).query()).toBeNull();
});

test('keeps a short label fully visible in a narrow sortable column', async () => {
	await render(TableHeaderTestHost);

	const points = page.getByRole('button', { name: 'Points' }).element();
	const label = points.querySelector('span');
	expect(label).not.toBeNull();
	expect(label?.textContent).toBe('Points');
	expect(label?.scrollWidth).toBeLessThanOrEqual(label?.clientWidth ?? 0);
	expect(getComputedStyle(label!).textOverflow).not.toBe('ellipsis');
});
