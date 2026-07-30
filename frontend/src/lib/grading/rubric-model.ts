import type { PhraseTone } from '$lib/annotations/models';

export type LocalizedText = Record<string, string>;

export type RubricPhrase = {
	id: string;
	points: number | null;
	text: LocalizedText;
	tone?: PhraseTone;
	group?: LocalizedText | null;
};

export type GradeScale = {
	max: number;
	step: number;
};

export type RubricType = 'matrix' | 'points' | 'scale';
export type RubricAggregation = 'sum' | 'average';

export type RubricColumn = {
	id: string;
	title: LocalizedText;
	/** Achievement level as a percentage from 0 to 100. */
	fraction: number;
};

export type RubricLevel = {
	id: string;
	columnId: string;
	descriptor: LocalizedText;
};

export type RubricCategory = {
	id: string;
	title: LocalizedText;
	maxPoints: number;
	phrases: RubricPhrase[];
	gradeScale?: GradeScale | null;
	levels?: RubricLevel[];
};

export type Rubric = {
	title: string;
	type: RubricType;
	aggregation: RubricAggregation;
	categories: RubricCategory[];
	/** Average aggregation only: the normalized category mean is projected onto this maximum. */
	outputMaxPoints?: number | null;
	/** Matrix rubrics only. */
	columns?: RubricColumn[];
};

export type VersionedRubric = {
	rubric: Rubric;
	revision: number;
};

export type RubricSummary = {
	exerciseId: number;
	title: string;
	maxTotal: number;
	revision: number;
	updatedAtMillis: number;
	type: RubricType;
	aggregation: RubricAggregation;
};

export type ExerciseOption = {
	id: number;
	name: Record<string, string>;
	weekName: Record<string, string>;
	maxPoints: number;
};

export function rubricExerciseMaximumValid(maxPoints: number | null): maxPoints is number {
	return maxPoints !== null && Number.isFinite(maxPoints) && maxPoints > 0;
}

export type RubricExerciseOption = ExerciseOption & {
	rubric: RubricSummary | null;
};
