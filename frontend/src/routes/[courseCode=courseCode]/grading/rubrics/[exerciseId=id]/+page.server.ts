import { loadRubricEditorPage } from '$lib/grading/server/rubric-page.server';
import { error } from '@sveltejs/kit';
import { requestContextFromEvent } from '$lib/server/backend';
import { idleNavbarSaveControls } from '$lib/navbar/workspace-navbar';

export async function load(event) {
	const exerciseId = Number(event.params.exerciseId);
	if (!Number.isFinite(exerciseId)) error(404, 'Exercise not found');

	const { course } = await event.parent();
	if (!course) {
		return {
			course: null,
			exerciseId,
			rubric: null,
			exercise: null,
			exercises: [],
			workspaceNavbar: undefined
		};
	}
	const data = await loadRubricEditorPage(requestContextFromEvent(event), course, exerciseId);
	const exerciseIndex = data.exercises.findIndex((exercise) => exercise.id === exerciseId);
	return {
		...data,
		workspaceNavbar: {
			kind: 'rubric-editor' as const,
			slug: course.slug,
			exerciseId,
			rubricTitle: data.exercises[exerciseIndex]?.rubric?.title ?? data.rubric?.rubric.title ?? '',
			exerciseIndex,
			exerciseCount: data.exercises.length,
			missingRubric: data.rubric === null && course.role !== 'TEACHER',
			isTeacher: course.role === 'TEACHER',
			isNew: data.rubric === null,
			canChangeType: data.rubric !== null,
			save: idleNavbarSaveControls()
		}
	};
}
