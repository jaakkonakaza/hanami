import { m } from '$lib/paraglide/messages';

export type AssessmentStatus = 'DRAFT' | 'READY' | 'SENT' | null;

type QueueMemberLike = {
	id: number;
	fullName: string | null;
};

type QueueEntryLike = {
	members: QueueMemberLike[];
	languageTags: string[];
};

export function memberNames(entry: QueueEntryLike): string {
	return entry.members.map((member) => member.fullName ?? String(member.id)).join(' · ');
}

export function languagesOf(entry: QueueEntryLike): string[] {
	return entry.languageTags;
}

type SearchableQueueEntry = QueueEntryLike & {
	studentId: number;
	submissionTags: string[];
};

export function queueEntryName(entry: SearchableQueueEntry): string {
	return entry.members.length > 1
		? memberNames(entry)
		: (entry.members.find((member) => member.id === entry.studentId)?.fullName ??
				String(entry.studentId));
}

export function matchesQueueEntry(entry: SearchableQueueEntry, query: string): boolean {
	const needle = query.trim().toLowerCase();
	return [queueEntryName(entry), ...entry.submissionTags].some((value) =>
		value.toLowerCase().includes(needle)
	);
}

export function statusLabel(status: AssessmentStatus): string | null {
	if (status === 'DRAFT') return m.grading_queue_status_draft();
	if (status === 'READY') return m.grading_queue_status_ready();
	if (status === 'SENT') return m.grading_queue_status_sent();
	return null;
}
