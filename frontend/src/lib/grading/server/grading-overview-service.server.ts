import { requestContext } from '$lib/server/backend';
import {
	loadAssignmentOverviewPage,
	type AssignmentOverviewPageQuery
} from './grading-overview.server';

export const gradingOverviewService = {
	assignments(
		input: {
			courseId: number;
		} & AssignmentOverviewPageQuery
	) {
		return loadAssignmentOverviewPage(requestContext(), input.courseId, input);
	}
};
