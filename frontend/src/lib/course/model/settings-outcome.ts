import type { VersionedCourseConfiguration } from '../course-configuration-models';
import type { RequestFailure } from '$lib/http/request-failure';

export type SaveCourseSettingsResult =
	| { ok: true; settings: VersionedCourseConfiguration }
	| { ok: false; conflict?: boolean; error: string; failure: RequestFailure };
