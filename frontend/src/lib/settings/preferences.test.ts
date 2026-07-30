import { describe, expect, it } from 'vitest';
import {
	coursePreferenceScope,
	EMPTY_USER_PREFERENCES,
	filterPreference,
	isCommentRailEnabled,
	isMarkdownModeEnabled,
	isPointerSelectionCommentCreationEnabled,
	preferenceScope,
	ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
	shouldCollapseTemplateBlocks
} from './preferences';

describe('user preferences', () => {
	it('uses validated scoped filter values and safe fallbacks', () => {
		const scope = preferenceScope('grading');
		const preferences = {
			...EMPTY_USER_PREFERENCES,
			filters: { [scope]: { status: 'READY', stale: 'unknown' } }
		};
		expect(filterPreference(preferences, scope, 'status', ['ALL', 'READY'], 'ALL')).toBe('READY');
		expect(filterPreference(preferences, scope, 'stale', ['ALL', 'READY'], 'ALL')).toBe('ALL');
		expect(filterPreference(preferences, scope, 'missing', ['ALL', 'READY'], 'ALL')).toBe('ALL');
	});

	it('keeps pointer-selection comment creation enabled unless explicitly disabled', () => {
		expect(isPointerSelectionCommentCreationEnabled(EMPTY_USER_PREFERENCES)).toBe(true);
		expect(
			isPointerSelectionCommentCreationEnabled({
				...EMPTY_USER_PREFERENCES,
				filters: {
					[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { pointerSelectionComments: false }
				}
			})
		).toBe(false);
		expect(
			isPointerSelectionCommentCreationEnabled({
				...EMPTY_USER_PREFERENCES,
				filters: {
					[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { pointerSelectionComments: 'false' }
				}
			})
		).toBe(true);
	});

	it('separates course-specific filter scopes', () => {
		expect(coursePreferenceScope('feedbacks', 7)).toBe('filter:feedbacks:7');
		expect(coursePreferenceScope('feedbacks', 7)).not.toBe(coursePreferenceScope('feedbacks', 8));
	});

	it('keeps the comment rail disabled unless explicitly enabled', () => {
		expect(isCommentRailEnabled(EMPTY_USER_PREFERENCES)).toBe(false);
		expect(
			isCommentRailEnabled({
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } }
			})
		).toBe(true);
		expect(
			isCommentRailEnabled({
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: 'true' } }
			})
		).toBe(false);
	});

	it('collapses templates unless explicitly disabled', () => {
		expect(shouldCollapseTemplateBlocks(EMPTY_USER_PREFERENCES)).toBe(true);
		expect(
			shouldCollapseTemplateBlocks({
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { collapseTemplateBlocks: false } }
			})
		).toBe(false);
		expect(
			shouldCollapseTemplateBlocks({
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { collapseTemplateBlocks: 'false' } }
			})
		).toBe(true);
	});

	it('enables Markdown mode only when explicitly selected', () => {
		expect(isMarkdownModeEnabled(EMPTY_USER_PREFERENCES)).toBe(false);
		expect(
			isMarkdownModeEnabled({
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { markdownMode: true } }
			})
		).toBe(true);
		expect(
			isMarkdownModeEnabled({
				...EMPTY_USER_PREFERENCES,
				filters: { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { markdownMode: 'true' } }
			})
		).toBe(false);
	});
});
