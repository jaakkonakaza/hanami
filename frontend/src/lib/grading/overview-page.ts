import type { Me } from '$lib/auth/session';
import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
import type { UserPreferences } from '$lib/settings/preferences';
import type {
	AssignmentOverviewPage,
	GradingOverviewSnapshot,
	OverviewExerciseCatalogEntry
} from './overview';

export type GradingOverviewPageData = {
	course: {
		id: number;
		slug: string;
		name: string;
		role: 'STUDENT' | 'ASSISTANT' | 'TEACHER';
	} | null;
	catalog: OverviewExerciseCatalogEntry[];
	assigned: AssignmentOverviewPage;
	overview: GradingOverviewSnapshot;
	staff: ConfiguredGraderView[];
	me?: Me | null;
	preferences?: UserPreferences;
};
