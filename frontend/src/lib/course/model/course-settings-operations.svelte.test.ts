import { describe, expect, it, vi } from 'vitest';
import { configuration } from '../course-configuration-test-fixtures';
import { CourseSettingsEditor } from './course-settings-editor.svelte';

const refresh = vi.hoisted(() => vi.fn());

vi.mock('../course-refresh-job', () => ({ waitForCourseRefresh: refresh }));

import {
	CourseSettingsOperations,
	type CourseSettingsOperationsServices
} from './course-settings-operations.svelte';

const job = {
	id: 'job-1',
	courseId: 7,
	kind: 'tags' as const,
	phase: 'queued',
	updatedAtMillis: 1
};

function deferred<T>() {
	let resolve!: (value: T) => void;
	let reject!: (reason?: unknown) => void;
	const promise = new Promise<T>((fulfill, fail) => {
		resolve = fulfill;
		reject = fail;
	});
	return { promise, resolve, reject };
}

function setup() {
	const refreshTags = vi.fn(async () => job);
	const services = {
		delete: vi.fn(async () => ({ ok: true as const })),
		save: vi.fn(async (settings) => ({ ok: true as const, settings })),
		refreshTags,
		refreshTemplates: vi.fn(async (courseId) => ({ ...job, courseId, kind: 'templates' as const })),
		resolveGrader: vi.fn(async () => ({
			userId: 1,
			username: 'grader',
			fullName: 'Grader',
			role: 'ASSISTANT' as const,
			languages: [],
			feedbackTags: [],
			gradingTags: []
		}))
	} satisfies CourseSettingsOperationsServices;
	const refreshPageData = vi.fn(async () => {});
	const notifications = { error: vi.fn(), conflict: vi.fn(), invalidEmail: vi.fn() };
	const editor = new CourseSettingsEditor(configuration(), [], () => true);
	const operations = new CourseSettingsOperations(editor, services, notifications, refreshPageData);
	return { editor, operations, refreshTags, refreshPageData, notifications };
}

describe('CourseSettingsOperations', () => {
	it('deduplicates a refresh while the first job is running', async () => {
		const pending = deferred<void>();
		refresh.mockReturnValueOnce(pending.promise);
		const { operations, refreshTags, refreshPageData } = setup();

		const first = operations.refreshTags();
		const duplicate = operations.refreshTags();
		await duplicate;

		expect(refreshTags).toHaveBeenCalledOnce();
		expect(operations.isBusy('tags')).toBe(true);
		pending.resolve();
		await first;
		expect(refreshPageData).toHaveBeenCalledOnce();
		expect(operations.isBusy('tags')).toBe(false);
	});

	it('does not reload settings after a refresh is closed', async () => {
		refresh.mockImplementationOnce(
			(_job, _onPhase, signal: AbortSignal) =>
				new Promise<void>((_resolve, reject) => {
					signal.addEventListener(
						'abort',
						() => reject(new DOMException('Aborted', 'AbortError')),
						{ once: true }
					);
				})
		);
		const { operations, refreshPageData, notifications } = setup();

		const running = operations.refreshTags();
		await vi.waitFor(() => expect(operations.isBusy('tags')).toBe(true));
		operations.close();
		await running;

		expect(refreshPageData).not.toHaveBeenCalled();
		expect(notifications.error).not.toHaveBeenCalled();
		expect(operations.isBusy('tags')).toBe(false);
	});

	it('preserves form edits when a grader CSV import returns newer server settings', async () => {
		const { editor, operations } = setup();
		editor.update({ name: 'Locally edited course name' });
		const imported = {
			...configuration(),
			revision: 2,
			graders: [
				{
					userId: 9,
					languages: [],
					feedbackTags: [],
					gradingTags: []
				}
			]
		};

		await operations.applyImported(imported);

		expect(editor.draft?.name).toBe('Locally edited course name');
		expect(editor.draft?.graders).toEqual(imported.graders);
		expect(editor.settings?.revision).toBe(2);
	});
});
