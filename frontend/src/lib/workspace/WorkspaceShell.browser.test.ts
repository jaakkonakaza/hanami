import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import WorkspaceShellTestHarness from './WorkspaceShellTestHarness.svelte';
import { WORKSPACE_PANEL_TRANSITION_MS } from './workspace-shell';

test('renders one fill panel with independently scrollable sized panels', async () => {
	await render(WorkspaceShellTestHarness, { props: { rail: true } });

	await expect.element(page.getByRole('group', { name: 'Files' })).toBeVisible();
	await expect.element(page.getByRole('group', { name: 'Content' })).toBeVisible();
	await expect.element(page.getByRole('group', { name: 'Comments' })).toBeVisible();
	expect(document.querySelectorAll('[role="separator"]')).toHaveLength(2);

	for (const id of ['#test-files', '#test-content', '#test-comments']) {
		const scroller = document.querySelector(id)?.querySelector('div');
		expect(scroller).not.toBeNull();
		expect(getComputedStyle(scroller!).overflowY).toBe('auto');
	}
});

test('keeps one stable panel tree and hides sized panels in the mobile layout', async () => {
	await page.viewport(767, 844);
	await render(WorkspaceShellTestHarness, {
		props: { mobile: true, rail: true }
	});

	const files = document.querySelector<HTMLElement>('#test-files');
	const comments = document.querySelector<HTMLElement>('#test-comments');
	expect(files).not.toBeNull();
	expect(comments).not.toBeNull();
	expect(getComputedStyle(files!).display).toBe('none');
	await expect.element(page.getByRole('group', { name: 'Content' })).toBeVisible();
	expect(getComputedStyle(comments!).display).toBe('none');
	await expect.element(page.getByTestId('mobile-workspace')).toBeVisible();

	await page.viewport(768, 844);
	await expect.element(page.getByRole('group', { name: 'Files' })).toBeVisible();
	await expect.element(page.getByRole('group', { name: 'Comments' })).toBeVisible();
	await expect.element(page.getByTestId('mobile-workspace')).not.toBeVisible();
	expect(
		Array.from(document.querySelectorAll<HTMLElement>('[role="separator"]')).every(
			(separator) => getComputedStyle(separator).display === 'flex'
		)
	).toBe(true);
});

test('supports keyboard resizing, reset, and a conditional rail', async () => {
	const onFilesPersist = vi.fn();
	await render(WorkspaceShellTestHarness, { props: { onFilesPersist } });
	const separator = document.querySelector<HTMLElement>('[role="separator"]');
	expect(separator).not.toBeNull();
	separator?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '22'));
	separator?.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '20'));
	expect(onFilesPersist).toHaveBeenNthCalledWith(1, 22);
	expect(onFilesPersist).toHaveBeenNthCalledWith(2, 20);
	await expect.element(page.getByRole('group', { name: 'Comments' })).not.toBeInTheDocument();
});

test('animates a sliding panel in both directions while resizing the fill panel', async () => {
	await page.viewport(1280, 800);
	await render(WorkspaceShellTestHarness, { props: { animated: true } });
	const toggle = page.getByRole('button', { name: 'Toggle comments' });
	const toggleButton = toggle.element() as HTMLButtonElement;
	const content = document.querySelector<HTMLElement>('#test-content')!;
	const fullWidth = content.getBoundingClientRect().width;

	toggleButton.click();
	await vi.waitFor(() => {
		const comments = document.querySelector<HTMLElement>('#test-comments');
		expect(comments?.getAnimations()).not.toHaveLength(0);
	});
	await new Promise((resolve) => setTimeout(resolve, 80));
	expect(content.getBoundingClientRect().width).toBeLessThan(fullWidth);

	await new Promise((resolve) => setTimeout(resolve, WORKSPACE_PANEL_TRANSITION_MS));
	const splitWidth = content.getBoundingClientRect().width;
	toggleButton.click();
	await vi.waitFor(() => {
		const comments = document.querySelector<HTMLElement>('#test-comments');
		expect(comments?.getAnimations()).not.toHaveLength(0);
	});
	await new Promise((resolve) => setTimeout(resolve, 80));
	expect(content.getBoundingClientRect().width).toBeGreaterThan(splitWidth);
	await vi.waitFor(() => expect(document.querySelector('#test-comments')).not.toBeInTheDocument());
	expect(content.getBoundingClientRect().width).toBeCloseTo(fullWidth, 0);
});

test('clamps percentage panels to their pixel minimum and exposes the effective ARIA range', async () => {
	await render(WorkspaceShellTestHarness, {
		props: { width: 600, minPixels: 200 }
	});
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;

	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuemin', '33'));
	expect(separator).toHaveAttribute('aria-valuenow', '33');
	separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '33'));
	expect(document.querySelector<HTMLElement>('#test-files')?.style.cssText).toContain(
		'--workspace-panel-min-width: 200px'
	);
});

test('refreshes the effective ARIA range when its container resizes', async () => {
	await render(WorkspaceShellTestHarness, {
		props: { width: 800, minPixels: 200 }
	});
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuemin', '25'));

	const container = separator.parentElement!;
	container.style.width = '500px';

	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuemin', '40'));
});

test('clamps percentage panels to their pixel maximum', async () => {
	await render(WorkspaceShellTestHarness, {
		props: { width: 1200, maxPixels: 300 }
	});
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;

	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuemax', '25'));
	separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '25'));
	expect(
		document.querySelector<HTMLElement>('#test-files')?.getBoundingClientRect().width
	).toBeCloseTo(300, 0);
});

test('cleans up pointer state and persists when pointer capture is lost', async () => {
	const onFilesPersist = vi.fn();
	await render(WorkspaceShellTestHarness, { props: { onFilesPersist } });
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;
	separator.setPointerCapture = vi.fn();
	separator.hasPointerCapture = vi.fn(() => true);
	separator.releasePointerCapture = vi.fn();

	separator.dispatchEvent(
		new PointerEvent('pointerdown', {
			bubbles: true,
			pointerId: 7,
			clientX: 180
		})
	);
	expect(document.body.classList.contains('select-none')).toBe(true);
	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 7,
			clientX: 270
		})
	);
	separator.dispatchEvent(new PointerEvent('lostpointercapture', { bubbles: true, pointerId: 7 }));

	expect(document.body.classList.contains('select-none')).toBe(false);
	expect(onFilesPersist).toHaveBeenCalledOnce();
});

test('previews a collapsible edge panel and restores it when the drag reverses', async () => {
	const onCommentsCollapse = vi.fn();
	await render(WorkspaceShellTestHarness, {
		props: { rail: true, collapsible: true, onCommentsCollapse }
	});
	const separators = document.querySelectorAll<HTMLElement>('[role="separator"]');
	const separator = separators[separators.length - 1];
	const comments = document.querySelector<HTMLElement>('#test-comments')!;
	separator.setPointerCapture = vi.fn();
	separator.hasPointerCapture = vi.fn(() => true);
	separator.releasePointerCapture = vi.fn();
	const edge = comments.getBoundingClientRect().right;

	separator.dispatchEvent(
		new PointerEvent('pointerdown', {
			bubbles: true,
			pointerId: 11,
			clientX: comments.getBoundingClientRect().left
		})
	);
	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 11,
			clientX: edge - 40
		})
	);
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '0'));
	expect(comments.getBoundingClientRect().width).toBeCloseTo(0, 0);

	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 11,
			clientX: edge - 320
		})
	);
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '320'));
	expect(comments.getBoundingClientRect().width).toBeCloseTo(320, 0);
	expect(onCommentsCollapse).not.toHaveBeenCalled();

	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 11,
			clientX: edge - 40
		})
	);
	separator.dispatchEvent(
		new PointerEvent('pointerup', {
			bubbles: true,
			pointerId: 11,
			clientX: edge - 40
		})
	);
	expect(onCommentsCollapse).toHaveBeenCalledOnce();
	await expect.element(page.getByRole('group', { name: 'Comments' })).not.toBeInTheDocument();
});

test('collapses the left edge panel live on the rail side of its divider', async () => {
	const onFilesCollapse = vi.fn();
	await render(WorkspaceShellTestHarness, {
		props: { leftCollapsible: true, onFilesCollapse }
	});
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;
	const files = document.querySelector<HTMLElement>('#test-files')!;
	separator.setPointerCapture = vi.fn();
	separator.hasPointerCapture = vi.fn(() => true);
	separator.releasePointerCapture = vi.fn();
	const edge = files.getBoundingClientRect().left;

	separator.dispatchEvent(
		new PointerEvent('pointerdown', {
			bubbles: true,
			pointerId: 12,
			clientX: files.getBoundingClientRect().right
		})
	);
	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 12,
			clientX: edge + 40
		})
	);
	await vi.waitFor(() => expect(separator).toHaveAttribute('aria-valuenow', '0'));
	expect(files.getBoundingClientRect().width).toBeCloseTo(0, 0);

	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 12,
			clientX: edge + 260
		})
	);
	await vi.waitFor(() => expect(files.getBoundingClientRect().width).toBeCloseTo(260, 0));
	expect(onFilesCollapse).not.toHaveBeenCalled();

	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 12,
			clientX: edge + 40
		})
	);
	separator.dispatchEvent(
		new PointerEvent('pointerup', {
			bubbles: true,
			pointerId: 12,
			clientX: edge + 40
		})
	);
	expect(onFilesCollapse).toHaveBeenCalledOnce();
	await expect.element(page.getByRole('group', { name: 'Files' })).not.toBeInTheDocument();
});

test('registers the outer column with the divider junction and moves the row partner', async () => {
	const onRowsPersist = vi.fn();
	await render(WorkspaceShellTestHarness, {
		props: { junctionEnabled: true, onRowsPersist }
	});
	await expect.element(page.getByTestId('junction-columns')).toHaveTextContent('registered');
	const separator = document.querySelector<HTMLElement>('[role="separator"]')!;
	separator.setPointerCapture = vi.fn();
	separator.hasPointerCapture = vi.fn(() => true);
	separator.releasePointerCapture = vi.fn();

	separator.dispatchEvent(
		new PointerEvent('pointerdown', {
			bubbles: true,
			pointerId: 9,
			clientX: 180,
			clientY: 100
		})
	);
	separator.dispatchEvent(
		new PointerEvent('pointermove', {
			bubbles: true,
			pointerId: 9,
			clientX: 220,
			clientY: 140
		})
	);
	await expect.element(page.getByTestId('row-position')).toHaveTextContent('140');
	separator.dispatchEvent(
		new PointerEvent('pointerup', {
			bubbles: true,
			pointerId: 9,
			clientX: 220,
			clientY: 140
		})
	);
	expect(onRowsPersist).toHaveBeenCalledOnce();
});
