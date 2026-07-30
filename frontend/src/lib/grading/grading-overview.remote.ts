import { query } from '$app/server';
import * as v from 'valibot';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { gradingCursorSchema } from './grading-pagination';
import { gradingOverviewService } from './server/grading-overview-service.server';
import { MAX_GRADING_SEARCH_CHARS } from './grading-limits';

const input = v.object({
	courseId: positiveSafeIntegerSchema,
	cursor: v.optional(v.nullable(gradingCursorSchema), null),
	search: v.optional(v.pipe(v.string(), v.maxLength(MAX_GRADING_SEARCH_CHARS)), ''),
	status: v.optional(v.picklist(['ALL', 'NOT_STARTED', 'DRAFT', 'READY', 'SENT']), 'ALL')
});

export const loadAssignmentOverviewPage = query(input, (value) =>
	gradingOverviewService.assignments(value)
);
