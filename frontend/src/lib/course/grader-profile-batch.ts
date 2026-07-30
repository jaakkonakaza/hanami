import type { ConfiguredGraderView } from './course-configuration-models';

export type GraderProfileReference = { courseId: number; userId: number };

export async function loadGraderProfileBatch(
	inputs: GraderProfileReference[],
	load: (courseId: number, userIds: number[]) => Promise<ConfiguredGraderView[]>
): Promise<(input: GraderProfileReference) => ConfiguredGraderView | null> {
	const userIdsByCourse = new Map<number, Set<number>>();
	for (const { courseId, userId } of inputs) {
		const userIds = userIdsByCourse.get(courseId) ?? new Set<number>();
		userIds.add(userId);
		userIdsByCourse.set(courseId, userIds);
	}

	const profilesByKey = new Map<string, ConfiguredGraderView>();
	await Promise.all(
		[...userIdsByCourse].map(async ([courseId, userIds]) => {
			const profiles = await load(courseId, [...userIds]);
			for (const profile of profiles) profilesByKey.set(key(courseId, profile.userId), profile);
		})
	);

	return ({ courseId, userId }) => profilesByKey.get(key(courseId, userId)) ?? null;
}

function key(courseId: number, userId: number): string {
	return `${courseId}:${userId}`;
}
