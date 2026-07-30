export const courseCatalogLoadKey = 'data:course-catalog';
export const courseSettingsLoadKey = (courseId: number) => `data:course-settings:${courseId}`;
export const feedbackListLoadKey = (courseId: number) => `data:feedback-list:${courseId}`;
export const codeQuestionListLoadKey = (courseId: number) => `data:code-questions:${courseId}`;
export const reviewWorkspaceLoadKey = (courseId: number, studentId: string) =>
	`data:review-workspace:${courseId}:${studentId}`;
export const rubricListLoadKey = (courseId: number) => `data:rubric-list:${courseId}`;
export const gradingOverviewLoadKey = (courseId: number) => `data:grading-overview:${courseId}`;
export const gradingQueueLoadKey = (courseId: number) => `data:grading-queue:${courseId}`;
export const gradingWorkspaceLoadKey = (courseId: number, exerciseId: number) =>
	`data:grading-workspace:${courseId}:${exerciseId}`;
