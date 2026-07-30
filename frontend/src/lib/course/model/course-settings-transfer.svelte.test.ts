import { describe, expect, it, vi } from 'vitest';
import {
	COURSE_SETTINGS_CSV_HEADER,
	type VersionedCourseConfiguration
} from '../course-configuration-models';
import {
	CourseSettingsTransferState,
	type CourseSettingsTransferServices
} from './course-settings-transfer.svelte';

function configuration(revision = 3): VersionedCourseConfiguration {
	return {
		revision,
		schemaVersion: 1,
		id: 42,
		slug: 'course-2026',
		name: 'Course',
		languages: ['en'],
		highlightLanguages: ['kotlin'],
		courseConfigUrl: null,
		templates: { automaticExtensions: true, extensions: [], excludedPathSegments: [] },
		ltiLoginUrl: null,
		listed: true,
		tags: [],
		visibleTagSlugs: [],
		graders: [],
		manualGradingExercises: []
	};
}

describe('CourseSettingsTransferState', () => {
	it('keeps the CSV editor open after a successful import', async () => {
		const current = configuration();
		const updated = configuration(4);
		const onImported = vi.fn(async () => undefined);
		const services = {
			gradersCsv: vi.fn(async () => `${COURSE_SETTINGS_CSV_HEADER}\n`),
			importGraders: vi.fn(async () => ({ ok: true as const, settings: updated }))
		} satisfies CourseSettingsTransferServices;
		const transfer = new CourseSettingsTransferState(
			() => current,
			new Set(['kotlin']),
			services,
			{
				jsonError: () => 'Invalid JSON',
				csvInvalid: 'Invalid CSV',
				csvUnavailableTags: 'Unavailable tags',
				operationFailed: 'Import failed'
			},
			onImported
		);

		await transfer.openCsv();
		expect(transfer.kind).toBe('csv');

		await expect(transfer.importFromCsv(`${COURSE_SETTINGS_CSV_HEADER}\n`)).resolves.toBeNull();
		expect(onImported).toHaveBeenCalledWith(updated);
		expect(transfer.kind).toBe('csv');
	});
});
