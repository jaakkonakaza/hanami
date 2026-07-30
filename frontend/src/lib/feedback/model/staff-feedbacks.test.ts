import { describe, expect, test } from 'vitest';
import type { StaffFeedbackStudent } from './staff-feedbacks';
import { formatStaffFeedbackDate, visibleStaffFeedbackStudents } from './staff-feedbacks';

const ada: StaffFeedbackStudent = {
	id: 42,
	name: 'Ada Lovelace',
	email: 'ada@example.test',
	tagSlugs: ['en'],
	participantPageUrl: null
};
const grace: StaffFeedbackStudent = {
	id: 43,
	name: 'Grace Hopper',
	email: 'grace@example.test',
	tagSlugs: ['en'],
	participantPageUrl: null
};

describe('staff feedback presentation', () => {
	test('keeps a selected student visible outside the initially loaded roster', () => {
		expect(visibleStaffFeedbackStudents([grace], [], '', ada)).toEqual([ada, grace]);
	});

	test('does not inject the selected student into real search results', () => {
		expect(visibleStaffFeedbackStudents([grace], [grace], 'Grace', ada)).toEqual([grace]);
	});

	test('formats timestamps in the existing local table format', () => {
		const result = formatStaffFeedbackDate('2026-07-18T12:05:00');
		expect(result).toMatch(/^2026-07-18 12:05$/);
	});
});
