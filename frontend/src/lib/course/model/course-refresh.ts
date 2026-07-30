import * as v from 'valibot';
import { readBoundedResponseText } from '$lib/http/bounded-response';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

export const courseRefreshJobSchema = v.object({
	id: v.string(),
	courseId: positiveSafeIntegerSchema,
	kind: v.picklist(['tags', 'templates']),
	phase: v.string(),
	updatedAtMillis: positiveSafeIntegerSchema
});

export type CourseRefreshJob = v.InferOutput<typeof courseRefreshJobSchema>;

export async function parseCourseRefreshJob(response: Response): Promise<CourseRefreshJob> {
	const source = await readBoundedResponseText(response, 4 * 1024, true);
	return v.parse(courseRefreshJobSchema, JSON.parse(source) as unknown);
}
