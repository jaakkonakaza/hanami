import { describe, expect, test } from 'vitest';
import { isAssessmentSaveConflict } from '$lib/grading/assessment-save-conflict';

describe('isAssessmentSaveConflict', () => {
	test.each([403, 409])('maps status %i to a revision conflict', (status) => {
		expect(isAssessmentSaveConflict(status)).toBe(true);
	});

	test.each([400, 404, 500])('does not map status %i to a revision conflict', (status) => {
		expect(isAssessmentSaveConflict(status)).toBe(false);
	});
});
