import { describe, expect, it } from 'vitest';
import { grader } from './course-configuration-test-fixtures';
import {
	countRemovedGraderTagClaims,
	COURSE_SLUG,
	HIGHLIGHT_LANGUAGE_ID,
	isValidHttpUrl,
	isValidExcludedPathSegment,
	isValidTemplateExtension,
	isLanguageSlug,
	LANGUAGE_SLUG,
	normalizeTemplateExtension,
	parseExcludedPathSegmentsInput,
	parseTemplateExtensionsInput,
	prioritizeCourseLanguage,
	reconcileGraderTagVisibility,
	TAG_SLUG,
	validateCourseSlug
} from './course-configuration-validation';

describe('course configuration validation', () => {
	it('normalizes template settings input without splitting exclusion segments on spaces', () => {
		expect(parseTemplateExtensionsInput('.PY, ts  PY')).toEqual(['py', 'ts']);
		expect(parseExcludedPathSegmentsInput('LIB, generated files, lib')).toEqual([
			'lib',
			'generated files'
		]);
	});

	it('accepts long language slugs and prioritizes a preferred language', () => {
		expect(isLanguageSlug('no')).toBe(true);
		expect(isLanguageSlug('estonian')).toBe(true);
		expect(isLanguageSlug('EN')).toBe(false);
		expect(isLanguageSlug('e')).toBe(false);
		expect(prioritizeCourseLanguage(['en', 'fi', 'sv'], 'sv')).toEqual(['sv', 'en', 'fi']);
	});

	it('enforces owned identifier length and boundary formats', () => {
		expect(LANGUAGE_SLUG.test('xx')).toBe(true);
		expect(LANGUAGE_SLUG.test('x'.repeat(20))).toBe(true);
		expect(LANGUAGE_SLUG.test(`_${'x'.repeat(20)}`)).toBe(false);
		expect(LANGUAGE_SLUG.test(`${'x'.repeat(20)}_`)).toBe(false);
		expect(HIGHLIGHT_LANGUAGE_ID.test('c')).toBe(true);
		expect(HIGHLIGHT_LANGUAGE_ID.test('c'.repeat(50))).toBe(true);
		expect(HIGHLIGHT_LANGUAGE_ID.test(`_${'c'.repeat(50)}`)).toBe(false);
		expect(HIGHLIGHT_LANGUAGE_ID.test(`${'c'.repeat(50)}_`)).toBe(false);
		expect(COURSE_SLUG.test('a')).toBe(true);
		expect(COURSE_SLUG.test('ab')).toBe(true);
		expect(COURSE_SLUG.test('a'.repeat(100))).toBe(true);
		expect(COURSE_SLUG.test(`_${'a'.repeat(100)}`)).toBe(false);
		expect(COURSE_SLUG.test(`${'a'.repeat(100)}_`)).toBe(false);
		expect(TAG_SLUG.test('x')).toBe(true);
		expect(TAG_SLUG.test('x'.repeat(50))).toBe(true);
		expect(TAG_SLUG.test(`_${'x'.repeat(50)}`)).toBe(false);
		expect(TAG_SLUG.test(`${'x'.repeat(50)}_`)).toBe(false);
	});

	it('classifies normalized, invalid, and reserved course slugs', () => {
		expect(validateCourseSlug('   ')).toBe('required');
		expect(validateCourseSlug(' Valid ')).toBe('format');
		expect(validateCourseSlug(' valid ')).toBeNull();
		for (const slug of [
			'api',
			'auth',
			'courses',
			'preview',
			'privacy',
			'settings',
			'signin',
			'lti'
		]) {
			expect(validateCourseSlug(slug)).toBe('reserved');
		}
	});

	it('normalizes and validates template extension input', () => {
		expect(isValidTemplateExtension('c')).toBe(true);
		expect(isValidTemplateExtension('typescript')).toBe(true);
		expect(isValidTemplateExtension('x'.repeat(16))).toBe(true);
		expect(isValidTemplateExtension('x'.repeat(17))).toBe(false);
		expect(isValidTemplateExtension('.py')).toBe(false);
		expect(normalizeTemplateExtension(' .PY ')).toBe('py');
		expect(normalizeTemplateExtension('.tar.gz')).toBe('tar.gz');
		expect(normalizeTemplateExtension('tar.gz')).toBe('tar.gz');
		expect(parseTemplateExtensionsInput('  .PY   ts,,  ')).toEqual(['py', 'ts']);
	});

	it('validates every excluded path segment boundary', () => {
		expect(isValidExcludedPathSegment('a')).toBe(true);
		expect(isValidExcludedPathSegment('a'.repeat(64))).toBe(true);
		for (const value of ['', 'a'.repeat(65), '.', '..', 'a/b', 'a\\b']) {
			expect(isValidExcludedPathSegment(value)).toBe(false);
		}
		expect(parseExcludedPathSegmentsInput(' LIB ,, generated files, lib ')).toEqual([
			'lib',
			'generated files'
		]);
	});

	it('validates integration fields before submitting them', () => {
		expect(isValidHttpUrl('')).toBe(true);
		expect(isValidHttpUrl('   ')).toBe(true);
		expect(isValidHttpUrl(' HTTP://example.test/path ')).toBe(true);
		expect(isValidHttpUrl('https://example.test/course.json')).toBe(true);
		expect(isValidHttpUrl('not a url')).toBe(false);
		expect(isValidHttpUrl('file:///tmp/course.json')).toBe(false);
		expect(isValidHttpUrl('ftp://example.test/course.json')).toBe(false);
		expect(isValidHttpUrl('https:')).toBe(false);
	});

	it('suspends hidden grader tag claims and restores them when the tag is shown again', () => {
		const graders = [grader(1, ['en'], ['andy', 'basic']), grader(2, ['fi'], [], ['andy'])];
		expect(countRemovedGraderTagClaims(graders, ['andy', 'basic'], ['basic'])).toBe(2);

		const hidden = reconcileGraderTagVisibility(graders, ['andy', 'basic'], ['basic'], {});
		expect(hidden.graders).toEqual([grader(1, ['en'], ['basic']), grader(2, ['fi'])]);
		expect(hidden.suspendedClaims).toEqual({
			'feedbackTags:andy': { 1: 0 },
			'gradingTags:andy': { 2: 0 }
		});

		const restored = reconcileGraderTagVisibility(
			hidden.graders,
			['basic'],
			['basic', 'andy'],
			hidden.suspendedClaims
		);
		expect(restored.graders).toEqual(graders);
		expect(restored.suspendedClaims).toEqual({});
	});

	it('leaves grader claims unchanged when visibility changes have no matching claims', () => {
		const graders = [grader(1, ['en'], ['kept'])];
		expect(reconcileGraderTagVisibility(graders, ['kept'], ['kept'], {})).toEqual({
			graders,
			suspendedClaims: {}
		});
		expect(reconcileGraderTagVisibility(graders, ['kept'], ['kept', 'missing'], {})).toEqual({
			graders,
			suspendedClaims: {}
		});
		expect(reconcileGraderTagVisibility(graders, ['missing', 'kept'], ['kept'], {})).toEqual({
			graders,
			suspendedClaims: {}
		});
		expect(
			reconcileGraderTagVisibility(graders, ['kept'], ['kept'], {
				'feedbackTags:kept': { 1: 0 }
			})
		).toEqual({ graders, suspendedClaims: { 'feedbackTags:kept': { 1: 0 } } });
	});
});
