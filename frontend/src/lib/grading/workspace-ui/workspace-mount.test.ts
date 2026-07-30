import { describe, expect, it } from 'vitest';
import type { GradingQueueEntry } from '$lib/grading/queue';
import type { InitialGradingStudent } from '$lib/grading/workspace';
import type { PreparedStudent } from './prepared-student-cache.svelte';
import { mountReady } from './workspace-mount';

function entry(overrides: Partial<GradingQueueEntry> = {}): GradingQueueEntry {
	return {
		studentId: 7,
		submissionId: 5002,
		submissionTime: null,
		autoGrade: null,
		submissionTags: [],
		languageTags: [],
		claimedTagSlugs: [],
		assessmentStatus: null,
		assessmentPoints: null,
		graderUserId: null,
		members: [],
		assigneeUserId: null,
		gradingMode: 'AUTOMATIC',
		...overrides
	};
}

function student(studentId = 7, submissionId: number | null = 5002): InitialGradingStudent {
	return {
		studentId,
		submissionId,
		status: 'ready',
		data: { assessment: null, submission: null, lockedByOtherGrader: false },
		initialFiles: []
	};
}

function prepared(student: InitialGradingStudent, submissionId: number | null): PreparedStudent {
	return { status: 'ready', submissionId, student };
}

describe('mountReady', () => {
	it('mounts the prepared row of the submission the entry names', () => {
		const row = student();

		expect(mountReady(entry(), { prepared: prepared(row, 5002), pageLoad: null })).toEqual({
			kind: 'mount',
			student: row
		});
	});

	it('ignores a prepared row left over from an earlier submission of the same student', () => {
		const stale = student();

		expect(
			mountReady(entry({ submissionId: 5003 }), { prepared: prepared(stale, 5002), pageLoad: null })
		).toEqual({ kind: 'mount', student: null });
	});

	it('loads a sent assessment instead of mounting it against a stale prepared row', () => {
		const stale = student();

		expect(
			mountReady(entry({ submissionId: 5003, assessmentStatus: 'SENT' }), {
				prepared: prepared(stale, 5002),
				pageLoad: null
			})
		).toEqual({ kind: 'load' });
	});

	it('loads a sent assessment whose row failed to stream with the page', () => {
		expect(
			mountReady(entry({ assessmentStatus: 'SENT' }), {
				prepared: undefined,
				pageLoad: { studentId: 7, status: 'error' }
			})
		).toEqual({ kind: 'load' });
	});

	it('mounts the page-load row of the requested student and refuses it once consumed', () => {
		const pageLoad = student();
		const sent = entry({ assessmentStatus: 'SENT' });

		expect(mountReady(sent, { prepared: undefined, pageLoad })).toEqual({
			kind: 'mount',
			student: pageLoad
		});
		expect(mountReady(sent, { prepared: undefined, pageLoad: null })).toEqual({ kind: 'load' });
	});

	it('does not answer for a different student', () => {
		expect(
			mountReady(entry({ studentId: 8 }), { prepared: undefined, pageLoad: student(7) })
		).toEqual({ kind: 'mount', student: null });
	});

	it('ignores a page-load row left over from an earlier submission of the same student', () => {
		expect(
			mountReady(entry({ submissionId: 5003 }), {
				prepared: undefined,
				pageLoad: student(7, 5002)
			})
		).toEqual({ kind: 'mount', student: null });
	});

	it('loads a sent assessment instead of mounting it against a stale page-load row', () => {
		expect(
			mountReady(entry({ submissionId: 5003, assessmentStatus: 'SENT' }), {
				prepared: undefined,
				pageLoad: student(7, 5002)
			})
		).toEqual({ kind: 'load' });
	});

	it('mounts a page-load row for a student without a submission', () => {
		const pageLoad = student(7, null);

		expect(mountReady(entry({ submissionId: null }), { prepared: undefined, pageLoad })).toEqual({
			kind: 'mount',
			student: pageLoad
		});
	});
});
