import { describe, expect, test } from 'vitest';
import {
	settingsSectionForViewport,
	settingsSectionNearestBoundary
} from './course-settings-scroll-spy';

describe('settingsSectionNearestBoundary', () => {
	const sections = [
		{ id: 'general', top: 100, bottom: 300 },
		{ id: 'templates', top: 316, bottom: 516 },
		{ id: 'tags', top: 532, bottom: 732 }
	];

	test.each([
		[0, 'general'],
		[200, 'general'],
		[308, 'general'],
		[309, 'templates'],
		[600, 'tags'],
		[900, 'tags']
	])('selects the section nearest boundary %s', (boundary, expected) => {
		expect(settingsSectionNearestBoundary(sections, boundary)).toBe(expected);
	});

	test('returns null without sections', () => {
		expect(settingsSectionNearestBoundary([], 200)).toBeNull();
	});
});

describe('settingsSectionForViewport', () => {
	const sections = [
		{ id: 'general', top: -40, bottom: 260 },
		{ id: 'templates', top: 276, bottom: 520 },
		{ id: 'integration', top: 536, bottom: 680 },
		{ id: 'deletion', top: 696, bottom: 820 }
	];
	const viewport = { top: 0, bottom: 600 };

	test('selects the first section at the start of the scroll region', () => {
		expect(settingsSectionForViewport(sections, viewport, false, 0)).toBe('general');
	});

	test('moves the activation line down the viewport as scrolling progresses', () => {
		expect(settingsSectionForViewport(sections, viewport, false, 0.9)).toBe('integration');
	});

	test('selects the final section at the end of the scroll region', () => {
		expect(settingsSectionForViewport(sections, viewport, true, 1)).toBe('deletion');
	});

	test('returns null without sections', () => {
		expect(settingsSectionForViewport([], viewport, true, 1)).toBeNull();
	});
});
