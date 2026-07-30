import { afterEach, expect, test } from 'vitest';
import { commands, page } from 'vitest/browser';
import { flushSync, hydrate, settled, tick, unmount } from 'svelte';
import WorkspaceNavbarPresenterTestHarness from './WorkspaceNavbarPresenterTestHarness.svelte';
import type { WorkspaceNavbarViewModel } from './workspace-navbar';

const { workspaceNavbars } = await commands.renderNavbarHydrationHarnesses();
const pointerParkingSelector = '[data-navbar-pointer-parking]';

async function parkPointerAwayFromNavbar(): Promise<void> {
	const parkingTarget = document.createElement('div');
	parkingTarget.dataset.navbarPointerParking = '';
	parkingTarget.style.cssText =
		'position: fixed; right: 0; bottom: 0; z-index: 2147483647; width: 8px; height: 8px;';
	document.body.append(parkingTarget);
	await page.elementLocator(parkingTarget).hover();
}

afterEach(() => {
	document.querySelectorAll(pointerParkingSelector).forEach((node) => node.remove());
});

type WorkspaceNavbarKind = WorkspaceNavbarViewModel['kind'];
type HydrationCase = {
	kind: WorkspaceNavbarKind;
	selectors: string[];
	actionSelector?: string;
};

function visualStyle(element: Element) {
	const style = getComputedStyle(element);
	return {
		display: style.display,
		fontFamily: style.fontFamily,
		fontSize: style.fontSize,
		fontStyle: style.fontStyle,
		fontWeight: style.fontWeight,
		lineHeight: style.lineHeight,
		paddingTop: style.paddingTop,
		paddingRight: style.paddingRight,
		paddingBottom: style.paddingBottom,
		paddingLeft: style.paddingLeft,
		borderRadius: style.borderRadius,
		backgroundColor: style.backgroundColor
	};
}

const cases: HydrationCase[] = [
	{
		kind: 'review',
		selectors: [
			'[data-review-navbar="actions"]',
			'[data-review-navbar="tools"]',
			'[data-navbar-combobox]',
			'[data-navbar-combobox] [data-part="control"]',
			'[data-document-load-more]',
			'[data-review-student-switcher]',
			'[data-review-email]',
			'[data-publication-status="draft"]',
			'[role="status"]'
		],
		actionSelector: '[data-review-student-switcher]'
	},
	{
		kind: 'grading-submissions',
		selectors: [
			'[data-grading-submissions-navbar="actions"]',
			'[data-grading-submissions-navbar="tools"]',
			'[data-navbar-combobox]'
		],
		actionSelector: 'button[aria-label="Auto-assign"]'
	},
	{
		kind: 'rubric-editor',
		selectors: [
			'[data-page-navbar="rubric-editor-actions"]',
			'[data-page-navbar="rubric-editor-mobile-title"]',
			'[data-page-navbar="rubric-editor-tools"]'
		],
		actionSelector: '[data-page-navbar="rubric-editor-actions"] button'
	},
	{
		kind: 'grading-workspace',
		selectors: [
			'[data-page-navbar="grading-workspace-actions"]',
			'[data-page-navbar="grading-workspace-tools"]',
			'[role="status"]'
		],
		actionSelector: '[data-page-navbar="grading-workspace-actions"] button'
	},
	{
		kind: 'course-settings',
		selectors: ['[data-page-navbar="course-settings-tools"]'],
		actionSelector: '[data-page-navbar="course-settings-tools"] button'
	},
	{
		kind: 'new-course',
		selectors: [
			'[data-page-navbar="new-course-actions"]',
			'[data-page-navbar="new-course-title"]',
			'[data-page-navbar="new-course-tools"]'
		],
		actionSelector: '[data-page-navbar="new-course-tools"] button:last-child'
	},
	{
		kind: 'code-question',
		selectors: ['[role="status"]']
	},
	{
		kind: 'staff-feedback',
		selectors: [
			'[data-page-navbar="staff-feedback-actions"]',
			'[data-page-navbar="staff-feedback-mobile-title"]'
		],
		actionSelector: '[data-page-navbar="staff-feedback-actions"] button'
	}
];

test.each(cases)(
	'keeps the $kind root-owned SSR navbar nodes and geometry when its live controller connects',
	async ({ kind, selectors, actionSelector }) => {
		await page.viewport(1200, 600);
		await parkPointerAwayFromNavbar();
		const target = document.createElement('div');
		target.innerHTML = workspaceNavbars[kind];
		document.body.append(target);

		const connect = target.querySelector<HTMLButtonElement>('[data-navbar-controller-connect]');
		const serverNodes = selectors.map((selector) => target.querySelector<HTMLElement>(selector));
		expect(connect).not.toBeNull();
		for (const node of serverNodes) expect(node).not.toBeNull();
		const classes = serverNodes.map((node) => node!.className);
		const dimensions = serverNodes.map((node) => {
			const rect = node!.getBoundingClientRect();
			return { width: rect.width, height: rect.height };
		});
		const reviewDropdown = target.querySelector('[data-navbar-combobox] [data-part="control"]');
		const reviewDropdownStyle = reviewDropdown ? visualStyle(reviewDropdown) : null;

		const component = hydrate(WorkspaceNavbarPresenterTestHarness, {
			target,
			props: { kind }
		});
		await settled();
		flushSync();

		expect(target.querySelector('[data-navbar-controller-connect]')).toBe(connect);
		selectors.forEach((selector, index) => {
			const node = target.querySelector<HTMLElement>(selector);
			expect(node).toBe(serverNodes[index]);
			expect(node!.className).toBe(classes[index]);
			const rect = node!.getBoundingClientRect();
			expect({ width: rect.width, height: rect.height }).toEqual(dimensions[index]);
		});
		if (reviewDropdown) {
			const hydratedDropdown = target.querySelector('[data-navbar-combobox] [data-part="control"]');
			expect(hydratedDropdown).toBe(reviewDropdown);
			expect(visualStyle(hydratedDropdown!)).toEqual(reviewDropdownStyle);
		}

		if (kind !== 'code-question') {
			flushSync(() => connect!.click());
			selectors.forEach((selector, index) => {
				const node = target.querySelector<HTMLElement>(selector);
				expect(node).toBe(serverNodes[index]);
				expect(node!.className).toBe(classes[index]);
				const rect = node!.getBoundingClientRect();
				expect({ width: rect.width, height: rect.height }).toEqual(dimensions[index]);
			});
			if (reviewDropdown) {
				const connectedDropdown = target.querySelector(
					'[data-navbar-combobox] [data-part="control"]'
				);
				expect(connectedDropdown).toBe(reviewDropdown);
				expect(visualStyle(connectedDropdown!)).toEqual(reviewDropdownStyle);
			}

			const action = target.querySelector<HTMLButtonElement>(actionSelector!);
			expect(action).not.toBeNull();
			flushSync(() => action!.click());
			expect(
				target.querySelector('[aria-label="Workspace navbar action count"]')?.textContent
			).toBe('1');
		}

		await unmount(component);
		target.remove();
	}
);

test('switches presenter kinds atomically during client navigation', async () => {
	const target = document.createElement('div');
	target.innerHTML = workspaceNavbars.review;
	document.body.append(target);

	const component = hydrate(WorkspaceNavbarPresenterTestHarness, {
		target,
		props: { kind: 'review' }
	});
	await settled();
	flushSync();

	expect(target.querySelector('[data-review-navbar="actions"]')).not.toBeNull();
	expect(target.querySelector('[data-grading-submissions-navbar="actions"]')).toBeNull();

	flushSync(() => component.showSubmissionsNavbar());
	await tick();
	await settled();
	flushSync();

	await expect
		.poll(() => target.querySelector('[aria-label="Workspace navbar kind"]')?.textContent)
		.toBe('grading-submissions');
	expect(target.querySelector('[data-review-navbar="actions"]')).toBeNull();
	expect(target.querySelector('[data-review-navbar="tools"]')).toBeNull();
	expect(target.querySelector('[data-grading-submissions-navbar="actions"]')).not.toBeNull();
	expect(target.querySelector('[data-grading-submissions-navbar="tools"]')).not.toBeNull();

	await unmount(component);
	target.remove();
});

test('opens submission-level A+ feedback from the grading workspace menu', async () => {
	const target = document.createElement('div');
	target.innerHTML = workspaceNavbars['grading-workspace'];
	document.body.append(target);

	const component = hydrate(WorkspaceNavbarPresenterTestHarness, {
		target,
		props: { kind: 'grading-workspace' }
	});
	await settled();
	flushSync();

	const connect = target.querySelector<HTMLButtonElement>('[data-navbar-controller-connect]');
	expect(connect).not.toBeNull();
	flushSync(() => connect!.click());
	await settled();

	await page.getByRole('button', { name: 'More actions' }).click();
	await page.getByRole('menuitem', { name: 'Show A+ feedback' }).click();

	await expect.element(page.getByRole('dialog', { name: 'A+ feedback' })).toBeVisible();
	const frame = document.querySelector<HTMLIFrameElement>('iframe[title="Preview A+ feedback"]');
	expect(frame?.getAttribute('srcdoc')).toContain('Automated A+ feedback');

	await unmount(component);
	target.remove();
});
