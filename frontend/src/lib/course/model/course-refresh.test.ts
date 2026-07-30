import { describe, expect, it } from 'vitest';
import { parseCourseRefreshJob } from './course-refresh';

describe('course refresh response boundary', () => {
	it.each([
		{ courseId: 0, updatedAtMillis: 1 },
		{ courseId: 1, updatedAtMillis: Number.MAX_SAFE_INTEGER + 1 }
	])('rejects unsafe refresh job identifiers and timestamps', async (invalid) => {
		await expect(
			parseCourseRefreshJob(
				Response.json({
					id: 'refresh-1',
					kind: 'tags',
					phase: 'ready',
					...invalid
				})
			)
		).rejects.toThrow();
	});
});
