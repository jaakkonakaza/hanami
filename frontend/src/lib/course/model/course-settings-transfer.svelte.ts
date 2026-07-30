import type { ConfigurationValidation } from '$lib/components/configuration-editor';
import {
	COURSE_SETTINGS_CSV_HEADER,
	type VersionedCourseConfiguration
} from '../course-configuration-models';
import type { CourseConfigurationTransferError } from '../configuration-transfer';
import type { EditableCourseConfiguration } from '../editable-course-configuration';

export type CourseSettingsTransferServices = {
	gradersCsv: (courseId: number) => PromiseLike<string>;
	importGraders: (
		courseId: number,
		revision: number,
		csv: string
	) => PromiseLike<
		{ ok: true; settings: VersionedCourseConfiguration } | { ok: false; error: string }
	>;
};

type TransferMessages = {
	jsonError: (error: CourseConfigurationTransferError) => string;
	csvInvalid: string;
	csvUnavailableTags: string;
	operationFailed: string;
};

export class CourseSettingsTransferState {
	kind = $state<'json' | 'csv' | null>(null);
	graderCsvSource = $state(`${COURSE_SETTINGS_CSV_HEADER}\n`);

	constructor(
		private readonly settings: () => VersionedCourseConfiguration | null,
		private readonly supportedHighlightLanguages: ReadonlySet<string>,
		private readonly services: CourseSettingsTransferServices,
		private readonly messages: TransferMessages,
		private readonly onImported: (settings: VersionedCourseConfiguration) => Promise<void>
	) {}

	openJson(): void {
		this.kind = 'json';
	}

	close(): void {
		this.kind = null;
	}

	async openCsv(): Promise<void> {
		const settings = this.settings();
		if (!settings) return;
		this.graderCsvSource = await this.services.gradersCsv(settings.id);
		this.kind = 'csv';
	}

	showCsv(): void {
		this.kind = 'csv';
	}

	async validateJson(
		source: string
	): Promise<ConfigurationValidation<EditableCourseConfiguration>> {
		const settings = this.settings();
		if (!settings) return { valid: false, error: this.messages.jsonError('invalid_json') };
		const { validateCourseConfigurationTransfer } = await import('../configuration-transfer');
		const result = validateCourseConfigurationTransfer(
			source,
			settings,
			this.supportedHighlightLanguages
		);
		return result.ok
			? { valid: true, value: result.value }
			: {
					valid: false,
					error: this.messages.jsonError(result.error),
					diagnostics: result.diagnostics
				};
	}

	async validateCsv(source: string): Promise<ConfigurationValidation<string>> {
		const settings = this.settings();
		if (!settings) return { valid: false, error: this.messages.csvInvalid };
		const { validateGraderCsvTransfer } = await import('../configuration-transfer');
		const result = validateGraderCsvTransfer(source, settings);
		return result.ok
			? { valid: true, value: result.value }
			: {
					valid: false,
					error:
						result.error === 'unavailable_tag'
							? this.messages.csvUnavailableTags
							: this.messages.csvInvalid,
					diagnostics: result.diagnostics
				};
	}

	async importFromCsv(csv: string): Promise<string | null> {
		const settings = this.settings();
		if (!settings) return this.messages.operationFailed;
		const result = await this.services.importGraders(settings.id, settings.revision, csv);
		if (!result.ok) return result.error;
		await this.accept(result.settings);
		return null;
	}

	private async accept(settings: VersionedCourseConfiguration): Promise<void> {
		await this.onImported(settings);
	}
}
