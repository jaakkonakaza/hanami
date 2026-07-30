import { describe, expect, it, vi } from 'vitest';
import type { AplusUserTag } from '$lib/aplus/user-tags';
import type {
	ConfiguredGraderView,
	VersionedCourseConfiguration
} from '$lib/course/course-configuration-models';
import { NewCourseDraftState, type NewCourseDraftServices } from './new-course-draft-state.svelte';

const targetCourse = {
	id: 99,
	name: 'Target Course',
	code: 'target',
	htmlUrl: 'https://plus.example.test/courses/99',
	configured: false
};

const tag = (slug: string): AplusUserTag => ({
	slug,
	name: slug,
	description: '',
	color: '#000',
	fontWhite: false
});

const profile = (userId: number): ConfiguredGraderView => ({
	userId,
	username: `grader-${userId}`,
	fullName: `Grader ${userId}`,
	role: 'ASSISTANT',
	languages: [],
	feedbackTags: [],
	gradingTags: []
});

function settings(
	id: number,
	overrides: Partial<VersionedCourseConfiguration> = {}
): VersionedCourseConfiguration {
	return {
		schemaVersion: 1,
		id,
		revision: 1,
		slug: `source-${id}`,
		name: `Source ${id}`,
		languages: ['en'],
		highlightLanguages: [],
		courseConfigUrl: null,
		templates: { automaticExtensions: true, extensions: [], excludedPathSegments: [] },
		ltiLoginUrl: null,
		listed: true,
		tags: [],
		visibleTagSlugs: [],
		graders: [],
		manualGradingExercises: [],
		...overrides
	};
}

function services(overrides: Partial<NewCourseDraftServices> = {}): NewCourseDraftServices {
	return {
		getDraftContext: vi.fn(async () => ({ tags: [tag('target')], ltiLoginUrl: null })),
		getSettings: vi.fn(async ({ courseId }) => settings(courseId)),
		getGradersCsv: vi.fn(async () => 'email;languages;feedbackTags;gradingTags\n'),
		getProfiles: vi.fn(async ({ userIds }) => userIds.map(profile)),
		resolveProfile: vi.fn(async () => profile(1)),
		createConfiguration: vi.fn(async () => ({
			ok: true as const,
			settings: { slug: 'target-course' }
		})),
		...overrides
	};
}

function state(api = services(), confirmRemovedClaims = vi.fn(() => true)) {
	return new NewCourseDraftState(
		targetCourse,
		[
			{ id: 1, name: 'First source', slug: 'first' },
			{ id: 2, name: 'Second source', slug: 'second' }
		],
		api,
		confirmRemovedClaims
	);
}

function deferred<T>() {
	let resolve!: (value: T) => void;
	const promise = new Promise<T>((fulfill) => (resolve = fulfill));
	return { promise, resolve };
}

describe('NewCourseDraftState', () => {
	it('keeps the newest copy request when an older request resolves last', async () => {
		const first = deferred<VersionedCourseConfiguration>();
		const second = deferred<VersionedCourseConfiguration>();
		const api = services({
			getSettings: vi.fn(({ courseId }) => (courseId === 1 ? first.promise : second.promise))
		});
		const draft = state(api);
		await draft.loadTargetContext();

		const firstLoad = draft.loadCopy(1);
		const secondLoad = draft.loadCopy(2);
		second.resolve(settings(2, { languages: ['fi'] }));
		await secondLoad;
		first.resolve(settings(1, { languages: ['sv'] }));
		await firstLoad;

		expect(draft.copyFromCourseId).toBe(2);
		expect(draft.languages).toEqual(['fi']);
		expect(draft.copySummary?.sourceName).toBe('Second source');
		expect(draft.loadingCopy).toBe(false);
	});

	it('exposes a stable target failure and re-enables the form', async () => {
		const draft = state(
			services({ getDraftContext: vi.fn(async () => Promise.reject(new Error('unavailable'))) })
		);

		expect(await draft.loadTargetContext()).toBe(false);
		expect(draft.operationError).toEqual({ kind: 'target-load', detail: 'unavailable' });
		expect(draft.availableTags).toEqual([]);
		expect(draft.loadingTarget).toBe(false);
		await draft.loadCopy(1);
		expect(draft.copyFromCourseId).toBeNull();
		expect(draft.operationError).toEqual({ kind: 'target-load', detail: 'unavailable' });
	});

	it('reconciles copied tags and graders against the target course', async () => {
		const api = services({
			getSettings: vi.fn(async () =>
				settings(1, {
					languages: ['en', 'fi'],
					visibleTagSlugs: ['target', 'source-only'],
					graders: [
						{
							userId: 1,
							languages: ['en'],
							feedbackTags: ['target', 'source-only'],
							gradingTags: []
						},
						{ userId: 2, languages: ['fi'], feedbackTags: [], gradingTags: [] }
					]
				})
			),
			getGradersCsv: vi.fn(
				async () =>
					'email;languages;feedbackTags;gradingTags\n' +
					'one@example.test;en;target;\n' +
					'two@example.test;fi;;\n'
			),
			getProfiles: vi.fn(async () => [profile(1)])
		});
		const draft = state(api);
		await draft.loadTargetContext();
		await draft.loadCopy(1);

		expect(draft.visibleTagSlugs).toEqual(['target']);
		expect(draft.graders).toEqual([
			{ userId: 1, languages: ['en'], feedbackTags: ['target'], gradingTags: [] }
		]);
		expect(draft.graderProfiles).toEqual({ 1: profile(1) });
		expect(draft.graderEmails).toEqual({ 1: 'one@example.test' });
		expect(draft.copySummary).toEqual({
			sourceName: 'First source',
			skippedTagCount: 1,
			skippedGraderCount: 1
		});
	});

	it('reconciles language and tag claims and respects rejected tag removal', async () => {
		const confirmRemoval = vi.fn(() => false);
		const draft = state(services(), confirmRemoval);
		await draft.loadTargetContext();
		draft.languages = ['en', 'fi'];
		draft.visibleTagSlugs = ['target'];
		draft.graders = [
			{ userId: 1, languages: ['en', 'fi'], feedbackTags: ['target'], gradingTags: [] }
		];

		draft.setLanguages(['fi']);
		expect(draft.graders[0]?.languages).toEqual(['fi']);
		expect(draft.setVisibleTags([])).toBe(false);
		expect(confirmRemoval).toHaveBeenCalledWith(1);
		expect(draft.visibleTagSlugs).toEqual(['target']);

		confirmRemoval.mockReturnValue(true);
		expect(draft.setVisibleTags([])).toBe(true);
		expect(draft.graders[0]?.feedbackTags).toEqual([]);
	});

	it('resolves and replaces the complete grader list from CSV rows', async () => {
		const resolveProfile = vi.fn(async ({ email }: { email: string }) =>
			profile(email === 'ada@example.test' ? 1 : 2)
		);
		const draft = state(services({ resolveProfile }));
		await draft.loadTargetContext();

		expect(
			await draft.replaceGraders([
				{
					email: 'ada@example.test',
					languages: ['en'],
					feedbackTags: ['target'],
					gradingTags: []
				},
				{
					email: 'grace@example.test',
					languages: [],
					feedbackTags: [],
					gradingTags: ['target']
				}
			])
		).toBeNull();

		expect(resolveProfile).toHaveBeenCalledTimes(2);
		expect(draft.graderEmails).toEqual({
			1: 'ada@example.test',
			2: 'grace@example.test'
		});
		expect(draft.graders).toEqual([
			{ userId: 1, languages: ['en'], feedbackTags: ['target'], gradingTags: [] },
			{ userId: 2, languages: [], feedbackTags: [], gradingTags: ['target'] }
		]);
	});

	it('disables the form while CSV graders are being resolved', async () => {
		const pendingProfile = deferred<ConfiguredGraderView>();
		const draft = state(
			services({
				resolveProfile: vi.fn(() => pendingProfile.promise)
			})
		);
		await draft.loadTargetContext();

		const replacement = draft.replaceGraders([
			{
				email: 'ada@example.test',
				languages: ['en'],
				feedbackTags: [],
				gradingTags: []
			}
		]);
		expect(draft.formDisabled).toBe(true);

		pendingProfile.resolve(profile(1));
		await replacement;
		expect(draft.formDisabled).toBe(false);
	});

	it('rejects invalid drafts before creation', async () => {
		const api = services();
		const draft = state(api);
		await draft.loadTargetContext();
		draft.slug = 'Bad slug';

		expect(draft.formValid).toBe(false);
		expect(await draft.create()).toEqual({ ok: false, reason: 'invalid' });
		expect(draft.operationError).toEqual({ kind: 'invalid' });
		expect(api.createConfiguration).not.toHaveBeenCalled();
	});

	it('keeps create failures in the state and returns the created slug on success', async () => {
		const createConfiguration = vi
			.fn<NewCourseDraftServices['createConfiguration']>()
			.mockResolvedValueOnce({ ok: false, error: 'conflict' })
			.mockResolvedValueOnce({ ok: true, settings: { slug: 'created-course' } });
		const draft = state(services({ createConfiguration }));
		await draft.loadTargetContext();

		expect(await draft.create()).toEqual({ ok: false, reason: 'failed' });
		expect(draft.operationError).toEqual({ kind: 'create', detail: 'conflict' });
		expect(draft.saving).toBe(false);
		expect(await draft.create()).toEqual({ ok: true, slug: 'created-course' });
		expect(draft.operationError).toBeNull();
		expect(draft.saving).toBe(false);
	});
});
