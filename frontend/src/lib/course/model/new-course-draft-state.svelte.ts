import type { AplusUserTag } from '$lib/aplus/user-tags';
import type {
	ConfiguredGraderView,
	CourseConfigurationDiscovery,
	VersionedCourseConfiguration
} from '$lib/course/course-configuration-models';
import {
	buildNewCourseDraftPayload,
	type NewCourseDraftPayload
} from '$lib/course/new-course-draft';
import { NewCourseDraftFieldsState } from './new-course-draft-fields.svelte';
import type { NewCourseGraderCsvRow } from '../new-course-configuration-transfer';
import { graderEmailsFromCsv } from '../new-course-grader-csv';
import { m } from '$lib/paraglide/messages';

export type ConfiguredCourseSource = { id: number; name: string; slug: string };

export type NewCourseDraftServices = {
	getDraftContext: (input: { courseId: number }) => Promise<{
		tags: AplusUserTag[];
		ltiLoginUrl: string | null;
	}>;
	getSettings: (input: { courseId: number }) => Promise<VersionedCourseConfiguration>;
	getGradersCsv: (input: { courseId: number }) => PromiseLike<string>;
	getProfiles: (input: { courseId: number; userIds: number[] }) => Promise<ConfiguredGraderView[]>;
	resolveProfile: (input: { courseId: number; email: string }) => Promise<ConfiguredGraderView>;
	createConfiguration: (
		payload: NewCourseDraftPayload
	) => Promise<{ ok: true; settings: { slug: string } } | { ok: false; error: string }>;
};

export type NewCourseDraftError = {
	kind: 'target-load' | 'copy-load' | 'grader-add' | 'invalid' | 'create';
	detail?: string;
};

export type NewCourseDraftCreateOutcome =
	| { ok: true; slug: string }
	| { ok: false; reason: 'invalid' | 'failed' };

export class NewCourseDraftState extends NewCourseDraftFieldsState {
	addingGrader = $state(false);
	copyFromCourseId = $state<number | null>(null);
	loadingCopy = $state(false);
	loadingTarget = $state(true);
	saving = $state(false);
	operationError = $state<NewCourseDraftError | null>(null);
	copySummary = $state<{
		sourceName: string;
		skippedTagCount: number;
		skippedGraderCount: number;
	} | null>(null);

	private copyGeneration = 0;
	private targetContextLoad: Promise<boolean> = Promise.resolve(false);

	constructor(
		readonly course: CourseConfigurationDiscovery,
		private readonly sources: ConfiguredCourseSource[],
		private readonly services: NewCourseDraftServices,
		confirmRemovedTagClaims: (count: number) => boolean
	) {
		super(course, confirmRemovedTagClaims);
	}

	get formDisabled(): boolean {
		return this.saving || this.loadingCopy || this.loadingTarget || this.addingGrader;
	}

	get formValid(): boolean {
		return this.fieldsValid;
	}

	loadTargetContext(): Promise<boolean> {
		this.targetContextLoad = this.fetchTargetContext();
		return this.targetContextLoad;
	}

	async loadCopy(sourceId: number | null): Promise<void> {
		const targetError = this.operationError?.kind === 'target-load' ? this.operationError : null;
		this.operationError = null;
		const generation = ++this.copyGeneration;
		this.copyFromCourseId = sourceId;
		if (sourceId === null) {
			this.loadingCopy = false;
			this.resetDraftFields();
			return;
		}

		this.loadingCopy = true;
		try {
			const targetLoaded = await this.targetContextLoad;
			if (generation !== this.copyGeneration) return;
			if (!targetLoaded) {
				this.copyFromCourseId = null;
				this.operationError = targetError ?? { kind: 'target-load' };
				return;
			}
			const [settings, graderCsv] = await Promise.all([
				this.services.getSettings({ courseId: sourceId }),
				this.services.getGradersCsv({ courseId: sourceId })
			]);
			if (generation !== this.copyGeneration) return;
			const profiles = await this.services.getProfiles({
				courseId: this.course.id,
				userIds: settings.graders.map((grader) => grader.userId)
			});
			if (generation !== this.copyGeneration) return;
			this.applySourceDraft(
				settings,
				profiles,
				graderEmailsFromCsv(
					graderCsv,
					settings.graders.map((grader) => grader.userId)
				),
				sourceId
			);
		} catch (error) {
			if (generation !== this.copyGeneration) return;
			this.copyFromCourseId = null;
			this.resetDraftFields();
			this.operationError = { kind: 'copy-load', detail: errorDetail(error) };
		} finally {
			if (generation === this.copyGeneration) this.loadingCopy = false;
		}
	}

	async addGrader(): Promise<void> {
		const email = this.addEmail.trim();
		if (!email) return;
		this.operationError = null;
		this.addingGrader = true;
		try {
			const profile = await this.services.resolveProfile({ courseId: this.course.id, email });
			if (!this.graders.some((grader) => grader.userId === profile.userId)) {
				this.graders = [
					...this.graders,
					{ userId: profile.userId, languages: [], feedbackTags: [], gradingTags: [] }
				];
				this.graderProfiles = { ...this.graderProfiles, [profile.userId]: profile };
				this.graderEmails = { ...this.graderEmails, [profile.userId]: email };
			}
			this.addEmail = '';
		} catch (error) {
			this.operationError = { kind: 'grader-add', detail: errorDetail(error) };
		} finally {
			this.addingGrader = false;
		}
	}

	async replaceGraders(rows: NewCourseGraderCsvRow[]): Promise<string | null> {
		this.operationError = null;
		this.addingGrader = true;
		try {
			const profiles = await Promise.all(
				rows.map((row) =>
					this.services.resolveProfile({ courseId: this.course.id, email: row.email })
				)
			);
			if (
				profiles.some(
					(profile, index) =>
						profiles.findIndex((candidate) => candidate.userId === profile.userId) !== index
				)
			) {
				return m.settings_transfer_invalid_csv();
			}
			this.graderProfiles = Object.fromEntries(
				profiles.map((profile) => [profile.userId, profile])
			);
			this.graderEmails = Object.fromEntries(
				profiles.map((profile, index) => [profile.userId, rows[index].email])
			);
			this.graders = profiles.map((profile, index) => ({
				userId: profile.userId,
				languages: [...rows[index].languages],
				feedbackTags: [...rows[index].feedbackTags],
				gradingTags: [...rows[index].gradingTags]
			}));
			return null;
		} catch (error) {
			return errorDetail(error) ?? m.settings_graders_add_failed();
		} finally {
			this.addingGrader = false;
		}
	}

	async create(): Promise<NewCourseDraftCreateOutcome> {
		this.operationError = null;
		const payload = buildNewCourseDraftPayload({
			courseId: this.course.id,
			copyFromCourseId: this.copyFromCourseId,
			slug: this.slug,
			name: this.name,
			languages: this.languages,
			highlightLanguages: this.highlightLanguages,
			listed: this.listed,
			courseConfigUrl: this.courseConfigUrl,
			visibleTagSlugs: this.visibleTagSlugs,
			availableTagSlugs: this.availableTags.map((tag) => tag.slug),
			graders: this.graders
		});
		if (!payload) {
			this.operationError = { kind: 'invalid' };
			return { ok: false, reason: 'invalid' };
		}

		this.saving = true;
		try {
			const result = await this.services.createConfiguration(payload);
			if (!result.ok) {
				this.operationError = { kind: 'create', detail: result.error };
				return { ok: false, reason: 'failed' };
			}
			return { ok: true, slug: result.settings.slug };
		} catch (error) {
			this.operationError = { kind: 'create', detail: errorDetail(error) };
			return { ok: false, reason: 'failed' };
		} finally {
			this.saving = false;
		}
	}

	private async fetchTargetContext(): Promise<boolean> {
		this.operationError = null;
		this.loadingTarget = true;
		try {
			const context = await this.services.getDraftContext({ courseId: this.course.id });
			this.applyTargetTags(context.tags);
			this.ltiLoginUrl = context.ltiLoginUrl;
			this.visibleTagSlugs =
				this.copyFromCourseId === null ? context.tags.map((tag) => tag.slug) : this.visibleTagSlugs;
			return true;
		} catch (error) {
			this.availableTags = [];
			this.ltiLoginUrl = null;
			this.operationError = { kind: 'target-load', detail: errorDetail(error) };
			return false;
		} finally {
			this.loadingTarget = false;
		}
	}

	private resetDraftFields(): void {
		this.reset();
		this.copySummary = null;
	}

	private applySourceDraft(
		settings: VersionedCourseConfiguration,
		profiles: ConfiguredGraderView[],
		graderEmails: Record<number, string>,
		sourceId: number
	): void {
		const copied = this.applyCopiedSettings(settings, profiles);
		this.graderEmails = Object.fromEntries(
			copied.graders.flatMap((grader) =>
				graderEmails[grader.userId] ? [[grader.userId, graderEmails[grader.userId]]] : []
			)
		);
		this.copySummary = {
			sourceName: this.sources.find((source) => source.id === sourceId)?.name ?? '',
			skippedTagCount: copied.skippedTagCount,
			skippedGraderCount: copied.skippedGraderCount
		};
	}
}

function errorDetail(error: unknown): string | undefined {
	return error instanceof Error ? error.message : undefined;
}
