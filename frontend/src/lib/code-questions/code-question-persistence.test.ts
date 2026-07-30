import { describe, expect, it, vi } from 'vitest';
import { SaveStatusState } from '$lib/stores/save-status.svelte';
import {
	CodeQuestionPersistence,
	type CodeQuestionSaveInput
} from './code-question-persistence.svelte';

const input = (title: string): CodeQuestionSaveInput => ({
	courseId: 1,
	requestId: 'Ab3dEf6hIj9K',
	title,
	retentionDays: 7,
	questions: []
});

describe('CodeQuestionPersistence', () => {
	it('coalesces saves and schedules edits made during an in-flight request', async () => {
		let title = 'First';
		let resolve!: (value: { status: 'saved'; updatedAtMillis: number }) => void;
		const submit = vi.fn(
			() =>
				new Promise<{ status: 'saved'; updatedAtMillis: number }>((done) => {
					resolve = done;
				})
		);
		const scheduleRetry = vi.fn();
		const status = new SaveStatusState();
		const persistence = new CodeQuestionPersistence(
			10,
			status,
			() => ({ fingerprint: title, input: input(title) }),
			submit,
			scheduleRetry
		);

		const first = persistence.save();
		title = 'Second';
		const coalesced = persistence.save();
		expect(submit).toHaveBeenCalledOnce();
		resolve({ status: 'saved', updatedAtMillis: 11 });
		await expect(first).resolves.toBe(true);
		await expect(coalesced).resolves.toBe(true);
		expect(status.value).toBe('unsaved');
		expect(scheduleRetry).toHaveBeenCalledOnce();
		expect(persistence.revision).toBe(11);
	});

	it('stops retrying after a revision conflict', async () => {
		const status = new SaveStatusState();
		const submit = vi.fn(async () => ({ status: 'conflict' as const }));
		const persistence = new CodeQuestionPersistence(
			10,
			status,
			() => ({ fingerprint: 'same', input: input('Question') }),
			submit,
			vi.fn()
		);

		await expect(persistence.save()).resolves.toBe(false);
		expect(persistence.conflicted).toBe(true);
		expect(status.value).toBe('conflict');
		await expect(persistence.save()).resolves.toBe(false);
		expect(submit).toHaveBeenCalledOnce();
	});
});
