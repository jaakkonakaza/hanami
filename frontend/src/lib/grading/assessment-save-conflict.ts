export function isAssessmentSaveConflict(status: number): boolean {
	return status === 403 || status === 409;
}
