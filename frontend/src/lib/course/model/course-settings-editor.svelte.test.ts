import { describe, expect, it, vi } from 'vitest';
import { configuration, grader } from '../course-configuration-test-fixtures';
import { editableCourseConfiguration } from '../editable-course-configuration';
import { CourseSettingsEditor } from './course-settings-editor.svelte';

const tags = [
	{ slug: 'group-a', name: 'Group A', description: '', color: '#fff', fontWhite: false },
	{ slug: 'group-b', name: 'Group B', description: '', color: '#000', fontWhite: true }
];

function settings() {
	return configuration({
		languages: ['en', 'fi'],
		tags,
		visibleTagSlugs: ['group-a', 'group-b'],
		graders: [grader(9, ['en', 'fi'], ['group-a', 'group-b'], ['group-b'])]
	});
}

describe('CourseSettingsEditor editable configuration', () => {
	it('leaves the draft unchanged when destructive tag reconciliation is declined', () => {
		const confirm = vi.fn(() => false);
		const editor = new CourseSettingsEditor(settings(), [], confirm);
		const before = structuredClone(editor.draft);
		const next = {
			...editableCourseConfiguration(settings()),
			languages: ['fi'],
			visibleTagSlugs: ['group-a']
		};

		expect(editor.applyEditableDraft(next)).toBe(false);
		expect(confirm).toHaveBeenCalledWith(2);
		expect(editor.draft).toEqual(before);
	});

	it('suspends hidden claims and restores them when JSON makes the tag visible again', () => {
		const confirm = vi.fn(() => true);
		const editor = new CourseSettingsEditor(settings(), [], confirm);
		const editable = editableCourseConfiguration(settings());

		expect(
			editor.applyEditableDraft({
				...editable,
				languages: ['fi'],
				visibleTagSlugs: ['group-a']
			})
		).toBe(true);
		expect(editor.draft?.graders).toEqual([grader(9, ['fi'], ['group-a'], [])]);
		expect(confirm).toHaveBeenCalledWith(2);

		expect(
			editor.applyEditableDraft({
				...editable,
				languages: ['en', 'fi'],
				visibleTagSlugs: ['group-a', 'group-b']
			})
		).toBe(true);
		expect(editor.draft?.graders).toEqual([grader(9, ['fi'], ['group-a', 'group-b'], ['group-b'])]);
		expect(confirm).toHaveBeenCalledTimes(1);
	});
});
