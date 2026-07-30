import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import CourseSettingsSectionsStoryHarness from './CourseSettingsSectionsStoryHarness.svelte';

test('keeps the settings navigation and content in one column on narrow screens', async () => {
	await page.viewport(700, 900);
	await render(CourseSettingsSectionsStoryHarness);

	const navigation = page.getByRole('navigation', { name: 'Course settings sections' }).element();
	const navigationHost = navigation.parentElement!;
	const grid = navigationHost.parentElement!;
	const content = grid.children[1] as HTMLElement;

	expect(getComputedStyle(grid).gridTemplateColumns.split(' ')).toHaveLength(1);
	expect(content.getBoundingClientRect().left).toBeCloseTo(
		navigationHost.getBoundingClientRect().left,
		0
	);
	expect(getComputedStyle(navigation).overflowX).toBe('auto');
});

test('uses the compact icon rail at the intermediate breakpoint', async () => {
	await page.viewport(883, 1044);
	await render(CourseSettingsSectionsStoryHarness);

	const navigation = page.getByRole('navigation', { name: 'Course settings sections' }).element();
	const navigationHost = navigation.parentElement!;
	const grid = navigationHost.parentElement!;
	const content = grid.children[1] as HTMLElement;
	const generalButton = navigation.querySelector<HTMLElement>(
		'[data-settings-section="settings-general"]'
	)!;
	const generalLabel = navigation.querySelector<HTMLElement>(
		'[data-settings-section="settings-general"] [data-settings-section-label]'
	)!;
	const generalIcon = generalButton.querySelector<SVGElement>('svg')!;

	expect(getComputedStyle(grid).gridTemplateColumns.split(' ')).toHaveLength(2);
	expect(content.getBoundingClientRect().left).toBeGreaterThan(
		navigationHost.getBoundingClientRect().right
	);
	expect(getComputedStyle(navigation).overflowX).toBe('visible');
	expect(generalButton.getBoundingClientRect().height).toBeGreaterThan(0);
	expect(
		generalIcon.getBoundingClientRect().left + generalIcon.getBoundingClientRect().width / 2
	).toBeCloseTo(
		generalButton.getBoundingClientRect().left + generalButton.getBoundingClientRect().width / 2,
		1
	);
	expect(getComputedStyle(generalLabel).opacity).toBe('0');
	expect(getComputedStyle(grid).transitionProperty).toContain('grid-template-columns');
	expect(getComputedStyle(grid).transitionDuration).not.toBe('0s');
});

test('expands the icon rail without changing the switcher height', async () => {
	await page.viewport(883, 800);
	await render(CourseSettingsSectionsStoryHarness);

	const navigation = page.getByRole('navigation', { name: 'Course settings sections' }).element();
	const generalButton = navigation.querySelector<HTMLElement>(
		'[data-settings-section="settings-general"]'
	)!;
	const generalLabel = navigation.querySelector<HTMLElement>(
		'[data-settings-section="settings-general"] [data-settings-section-label]'
	)!;
	const compactNavigationHeight = navigation.getBoundingClientRect().height;
	const compactButtonHeight = generalButton.getBoundingClientRect().height;

	await page.viewport(1100, 800);
	await new Promise((resolve) => setTimeout(resolve, 250));

	expect(navigation.getBoundingClientRect().height).toBeCloseTo(compactNavigationHeight, 1);
	expect(generalButton.getBoundingClientRect().height).toBeCloseTo(compactButtonHeight, 1);
	expect(getComputedStyle(generalLabel).opacity).toBe('1');
});
