type AssigneeEntry = {
	studentId: number;
	assigneeUserId: number | null;
};

export type AssignmentEditState = {
	exerciseId: number | null;
	overrides: Record<number, number | null>;
	versions: Record<number, number>;
};

export type AssignmentChange = {
	exerciseId: number;
	studentId: number;
	previous: number | null;
	version: number;
};

export function createAssignmentEditState(exerciseId: number | null): AssignmentEditState {
	return { exerciseId, overrides: {}, versions: {} };
}

export function switchAssignmentExercise(
	state: AssignmentEditState,
	exerciseId: number | null
): AssignmentEditState {
	return state.exerciseId === exerciseId ? state : createAssignmentEditState(exerciseId);
}

export function assigneeValues(
	entries: AssigneeEntry[],
	state: AssignmentEditState,
	exerciseId: number | null
): Record<number, number | null> {
	const stored = Object.fromEntries(
		entries.map((entry) => [entry.studentId, entry.assigneeUserId])
	);
	return state.exerciseId === exerciseId ? { ...stored, ...state.overrides } : stored;
}

export function beginAssignmentChange(
	state: AssignmentEditState,
	entries: AssigneeEntry[],
	exerciseId: number,
	studentId: number,
	next: number | null
): { state: AssignmentEditState; change: AssignmentChange } {
	const current = switchAssignmentExercise(state, exerciseId);
	const previous = assigneeValues(entries, current, exerciseId)[studentId] ?? null;
	const version = (current.versions[studentId] ?? 0) + 1;
	return {
		state: {
			...current,
			overrides: { ...current.overrides, [studentId]: next },
			versions: { ...current.versions, [studentId]: version }
		},
		change: { exerciseId, studentId, previous, version }
	};
}

export function rollbackAssignmentChange(
	state: AssignmentEditState,
	change: AssignmentChange
): AssignmentEditState {
	if (
		state.exerciseId !== change.exerciseId ||
		state.versions[change.studentId] !== change.version
	) {
		return state;
	}
	return {
		...state,
		overrides: { ...state.overrides, [change.studentId]: change.previous }
	};
}

export function replaceAssignmentValues(
	state: AssignmentEditState,
	exerciseId: number,
	values: Record<number, number | null>
): AssignmentEditState {
	const current = switchAssignmentExercise(state, exerciseId);
	return { ...current, overrides: values };
}
