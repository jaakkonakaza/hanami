import { describe, expect, it, vi } from 'vitest';
import type { ConfiguredGraderView } from './course-configuration-models';
import { loadGraderProfileBatch } from './grader-profile-batch';

const grader = (userId: number, username: string): ConfiguredGraderView => ({
	userId,
	username,
	fullName: username,
	role: 'ASSISTANT',
	languages: [],
	feedbackTags: [],
	gradingTags: []
});

describe('loadGraderProfileBatch', () => {
	it('loads each course once, deduplicates user IDs, and keeps course identities separate', async () => {
		const load = vi.fn(async (courseId: number, userIds: number[]) =>
			courseId === 1
				? userIds.map((userId) => grader(userId, `course-one-${userId}`))
				: [grader(7, 'course-two-seven')]
		);
		const resolve = await loadGraderProfileBatch(
			[
				{ courseId: 1, userId: 7 },
				{ courseId: 1, userId: 7 },
				{ courseId: 1, userId: 9 },
				{ courseId: 2, userId: 7 },
				{ courseId: 2, userId: 8 }
			],
			load
		);

		expect(load).toHaveBeenCalledTimes(2);
		expect(load).toHaveBeenCalledWith(1, [7, 9]);
		expect(load).toHaveBeenCalledWith(2, [7, 8]);
		expect(resolve({ courseId: 1, userId: 7 })?.username).toBe('course-one-7');
		expect(resolve({ courseId: 2, userId: 7 })?.username).toBe('course-two-seven');
		expect(resolve({ courseId: 2, userId: 8 })).toBeNull();
	});
});
