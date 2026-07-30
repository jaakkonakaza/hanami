import type { Me } from '$lib/auth/session';
import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
import type { GradingQueue } from '$lib/grading/queue';
import type { UserPreferences } from '$lib/settings/preferences';
import type { CourseRole } from '$lib/auth/course-role';

type GradingExerciseOption = {
	exerciseId: number;
	title: string;
};

export type GradingSubmissionsPageData = {
	course: { id: number; slug: string; name: string; role: CourseRole } | null;
	lang: string;
	exerciseOptions: GradingExerciseOption[];
	staff: ConfiguredGraderView[];
	exerciseId: number | null;
	rubricMaxPoints: number | null;
	queue: GradingQueue | null;
	me?: Me | null;
	preferences?: UserPreferences;
};
