import { describe, expect, it } from 'vitest';
import { matchesQueueEntry, queueEntryName } from './queueEntry';

const entry = {
	studentId: 12,
	submissionTags: ['suspicious', 'needs-review'],
	languageTags: ['en'],
	members: [
		{
			id: 12,
			fullName: 'Alice Example'
		}
	]
};

describe('grading queue search', () => {
	it('matches names and submission tags case-insensitively', () => {
		expect(matchesQueueEntry(entry, ' alice ')).toBe(true);
		expect(matchesQueueEntry(entry, 'REVIEW')).toBe(true);
	});

	it('rejects unrelated queries', () => {
		expect(matchesQueueEntry(entry, 'bob')).toBe(false);
	});

	it('uses every member name for group submissions', () => {
		const group = {
			...entry,
			languageTags: ['en', 'fi'],
			members: [entry.members[0], { id: 13, fullName: 'Bob Example' }]
		};

		expect(queueEntryName(group)).toBe('Alice Example · Bob Example');
		expect(matchesQueueEntry(group, 'bob')).toBe(true);
	});
});
