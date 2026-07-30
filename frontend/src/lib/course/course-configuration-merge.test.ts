import { describe, expect, it } from 'vitest';
import { mergeConcurrentCourseConfiguration } from './course-configuration-merge';
import { configuration, grader } from './course-configuration-test-fixtures';

describe('concurrent course configuration merge', () => {
	it('preserves edits made after a settings save started', () => {
		const draftAtSaveStart = configuration({ name: 'Submitted' });
		const saved = configuration({ name: 'Submitted', revision: 2 });
		const current = configuration({ name: 'Submitted', listed: false });

		expect(mergeConcurrentCourseConfiguration(saved, draftAtSaveStart, current)).toEqual({
			...saved,
			listed: false
		});
	});

	it('preserves syntax language edits made after a settings save started', () => {
		const before = configuration({ highlightLanguages: ['python'] });
		const saved = configuration({ revision: 2, highlightLanguages: ['python'] });
		const current = configuration({ highlightLanguages: ['python', 'kotlin'] });

		expect(mergeConcurrentCourseConfiguration(saved, before, current).highlightLanguages).toEqual([
			'python',
			'kotlin'
		]);
	});

	it('preserves template edits made after a settings save started', () => {
		const before = configuration();
		const saved = configuration({ revision: 2 });
		const current = configuration({
			templates: {
				automaticExtensions: false,
				extensions: ['py'],
				excludedPathSegments: ['lib']
			}
		});

		expect(mergeConcurrentCourseConfiguration(saved, before, current).templates).toEqual(
			current.templates
		);
	});

	it('replays only the grader fields edited after save start onto normalized server data', () => {
		const oldTag = { slug: 'old', name: 'Old', description: '', color: '#fff', fontWhite: false };
		const keptTag = {
			slug: 'kept',
			name: 'Kept',
			description: '',
			color: '#000',
			fontWhite: true
		};
		const draftAtSaveStart = configuration({
			tags: [oldTag, keptTag],
			visibleTagSlugs: ['old', 'kept'],
			graders: [grader(1, ['en'], ['old']), grader(2, ['en'], ['old', 'kept'])]
		});
		const saved = configuration({
			revision: 2,
			tags: [keptTag],
			visibleTagSlugs: ['kept'],
			graders: [grader(1, ['en']), grader(2, ['en'], ['kept'])]
		});
		const current = configuration({
			...draftAtSaveStart,
			graders: [grader(1, ['en'], ['old']), grader(2, [], ['old', 'kept'])]
		});

		expect(mergeConcurrentCourseConfiguration(saved, draftAtSaveStart, current)).toEqual({
			...saved,
			graders: [grader(1, ['en']), grader(2, [], ['kept'])]
		});
	});

	it('three-way merges manual grading exercises', () => {
		const before = configuration({ manualGradingExercises: [101] });
		const saved = configuration({ revision: 2, manualGradingExercises: [101] });
		const current = configuration({ manualGradingExercises: [101, 202] });

		expect(
			mergeConcurrentCourseConfiguration(saved, before, current).manualGradingExercises
		).toEqual([101, 202]);

		const savedOnServer = configuration({ revision: 2, manualGradingExercises: [303] });
		const unchangedLocally = configuration({ manualGradingExercises: [101] });
		expect(
			mergeConcurrentCourseConfiguration(savedOnServer, before, unchangedLocally)
				.manualGradingExercises
		).toEqual([303]);
	});

	it('replays concurrent grader additions and removals against the server response', () => {
		const before = configuration({
			graders: [grader(1, ['en']), grader(2, [])]
		});
		const saved = configuration({ ...before, revision: 2 });
		const current = configuration({
			...before,
			graders: [grader(2, []), grader(3, ['en'])]
		});

		expect(mergeConcurrentCourseConfiguration(saved, before, current).graders).toEqual([
			grader(2, []),
			grader(3, ['en'])
		]);
	});

	it('filters concurrent grader edits against server-owned languages and tags', () => {
		const knownTag = {
			slug: 'kept',
			name: 'Kept',
			description: '',
			color: '#000',
			fontWhite: true
		};
		const removedTag = { ...knownTag, slug: 'removed', name: 'Removed' };
		const before = configuration({
			languages: ['en', 'fi'],
			tags: [knownTag, removedTag],
			visibleTagSlugs: ['kept', 'removed'],
			graders: [grader(1, ['en'], ['kept'], ['kept'])]
		});
		const saved = configuration({
			revision: 2,
			languages: ['en'],
			tags: [knownTag],
			visibleTagSlugs: ['kept'],
			graders: [grader(1, ['en'], ['kept'], ['kept']), grader(2, ['en'], ['kept'], ['kept'])]
		});
		const current = configuration({
			...before,
			graders: [
				grader(1, ['fi'], ['removed'], ['kept', 'removed']),
				grader(3, ['fi', 'en'], ['removed', 'kept'], ['removed', 'kept'])
			]
		});

		expect(mergeConcurrentCourseConfiguration(saved, before, current).graders).toEqual([
			grader(1, [], [], ['kept']),
			grader(2, ['en'], ['kept'], ['kept']),
			grader(3, ['en'], ['kept'], ['kept'])
		]);
	});

	it('keeps server-created graders and ignores duplicate local additions', () => {
		const before = configuration({ graders: [] });
		const saved = configuration({ revision: 2, graders: [grader(1, ['en'])] });
		const current = configuration({ graders: [grader(1, ['en']), grader(2, ['en'])] });

		expect(mergeConcurrentCourseConfiguration(saved, before, current).graders).toEqual([
			grader(1, ['en']),
			grader(2, ['en'])
		]);
	});

	it('removes concurrently selected tags that the server no longer exposes', () => {
		const kept = { slug: 'kept', name: 'Kept', description: '', color: '', fontWhite: false };
		const removed = { ...kept, slug: 'removed', name: 'Removed' };
		const before = configuration({ tags: [kept, removed], visibleTagSlugs: ['kept'] });
		const saved = configuration({ revision: 2, tags: [kept], visibleTagSlugs: ['kept'] });
		const current = configuration({ tags: [kept, removed], visibleTagSlugs: ['kept', 'removed'] });

		expect(mergeConcurrentCourseConfiguration(saved, before, current).visibleTagSlugs).toEqual([
			'kept'
		]);
	});
});
