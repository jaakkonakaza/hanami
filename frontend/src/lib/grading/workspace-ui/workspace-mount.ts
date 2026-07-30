import type { GradingQueueEntry } from '$lib/grading/queue';
import type { InitialGradingStudent } from '$lib/grading/workspace';
import type { PreparedStudent } from './prepared-student-cache.svelte';

export type MountCandidates = {
	prepared: PreparedStudent | undefined;
	/**
	 * The row streamed with the page load, or null once a mount has consumed it: it answers for the
	 * queue as it was requested, so a later selection must load a fresh one.
	 */
	pageLoad: InitialGradingStudent | null;
};

type MountDecision = { kind: 'mount'; student: InitialGradingStudent | null } | { kind: 'load' };

function mountCandidate(
	entry: GradingQueueEntry,
	candidates: MountCandidates
): InitialGradingStudent | null {
	const { prepared, pageLoad } = candidates;
	if (prepared?.status === 'ready' && prepared.submissionId === entry.submissionId) {
		return prepared.student;
	}
	if (pageLoad === null || pageLoad.studentId !== entry.studentId) return null;
	return pageLoad.status !== 'ready' || pageLoad.submissionId === entry.submissionId
		? pageLoad
		: null;
}

/**
 * A SENT assessment must mount with its stored row so the workspace can present the rubric snapshot
 * it was published under. A candidate answers only for the submission the queue entry currently
 * names; anything else has to be loaded first.
 */
export function mountReady(entry: GradingQueueEntry, candidates: MountCandidates): MountDecision {
	const candidate = mountCandidate(entry, candidates);
	if (entry.assessmentStatus === 'SENT' && candidate?.status !== 'ready') return { kind: 'load' };
	return { kind: 'mount', student: candidate };
}
