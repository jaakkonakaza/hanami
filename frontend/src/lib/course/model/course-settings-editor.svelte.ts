import type {
	ConfiguredGraderView,
	CourseGrader,
	GraderTagVisibilityUpdate,
	SuspendedGraderTagClaims,
	VersionedCourseConfiguration
} from '../course-configuration-models';
import { mergeConcurrentCourseConfiguration } from '../course-configuration-merge';
import {
	countRemovedGraderTagClaims,
	isValidExcludedPathSegment,
	isValidHttpUrl,
	isValidTemplateExtension,
	reconcileGraderTagVisibility
} from '../course-configuration-validation';
import type { EditableCourseConfiguration } from '../editable-course-configuration';

export class CourseSettingsEditor {
	settings = $state.raw<VersionedCourseConfiguration | null>(null);
	draft = $state.raw<VersionedCourseConfiguration | null>(null);
	staff = $state.raw<ConfiguredGraderView[]>([]);
	suspendedTagClaims = $state.raw<SuspendedGraderTagClaims>({});

	constructor(
		settings: VersionedCourseConfiguration | null,
		staff: ConfiguredGraderView[],
		private readonly confirmRemovedTagClaims: (count: number) => boolean
	) {
		this.settings = settings;
		this.draft = settings ? cloneCourseSettings(settings) : null;
		this.staff = staff;
	}

	get dirty(): boolean {
		return (
			this.settings !== null && this.draft !== null && !sameSettings(this.settings, this.draft)
		);
	}

	get fingerprint(): string | null {
		return this.draft === null ? null : JSON.stringify(this.draft);
	}

	get courseConfigUrlValid(): boolean {
		return this.draft !== null && isValidHttpUrl(this.draft.courseConfigUrl ?? '');
	}

	get nameValid(): boolean {
		return this.draft !== null && this.draft.name.trim().length > 0;
	}

	get templateExtensionsValid(): boolean {
		return (
			this.draft !== null &&
			this.draft.templates.extensions.length <= 64 &&
			this.draft.templates.extensions.every(isValidTemplateExtension)
		);
	}

	get templateExclusionsValid(): boolean {
		return (
			this.draft !== null &&
			this.draft.templates.excludedPathSegments.length <= 64 &&
			this.draft.templates.excludedPathSegments.every(isValidExcludedPathSegment)
		);
	}

	get valid(): boolean {
		return (
			this.draft !== null &&
			this.nameValid &&
			this.draft.languages.length > 0 &&
			this.courseConfigUrlValid &&
			this.templateExtensionsValid &&
			this.templateExclusionsValid
		);
	}

	sync(settings: VersionedCourseConfiguration | null, staff: ConfiguredGraderView[]): void {
		if (!settings) return;
		const serverChanged = this.settings?.revision !== settings.revision;
		const hadLocalChanges = this.dirty;
		this.settings = settings;
		if (!this.draft || serverChanged) {
			this.draft = cloneCourseSettings(settings);
			this.suspendedTagClaims = {};
		}
		if (!hadLocalChanges || serverChanged) this.staff = staff;
	}

	update(patch: Partial<VersionedCourseConfiguration>): void {
		if (this.draft) this.draft = { ...this.draft, ...patch };
	}

	applyEditableDraft(settings: EditableCourseConfiguration): boolean {
		if (!this.draft) return false;
		const reconciled = this.reconcileVisibleTags(settings.visibleTagSlugs);
		if (!reconciled) return false;
		this.suspendedTagClaims = reconciled.suspendedClaims;
		this.draft = cloneCourseSettings({
			...this.draft,
			...settings,
			graders: reconciled.graders.map((grader) => ({
				...grader,
				languages: grader.languages.filter((language) => settings.languages.includes(language))
			}))
		});
		return true;
	}

	setLanguages(languages: string[]): void {
		if (!this.draft) return;
		this.update({
			languages,
			graders: this.draft.graders.map((grader) => ({
				...grader,
				languages: grader.languages.filter((language) => languages.includes(language))
			}))
		});
	}

	setVisibleTags(next: string[]): boolean {
		if (!this.draft) return false;
		const reconciled = this.reconcileVisibleTags(next);
		if (!reconciled) return false;
		this.suspendedTagClaims = reconciled.suspendedClaims;
		this.update({ visibleTagSlugs: next, graders: reconciled.graders });
		return true;
	}

	private reconcileVisibleTags(next: string[]): GraderTagVisibilityUpdate | null {
		if (!this.draft) return null;
		const removedClaims = countRemovedGraderTagClaims(
			this.draft.graders,
			this.draft.visibleTagSlugs,
			next
		);
		if (removedClaims > 0 && !this.confirmRemovedTagClaims(removedClaims)) return null;
		return reconcileGraderTagVisibility(
			this.draft.graders,
			this.draft.visibleTagSlugs,
			next,
			this.suspendedTagClaims
		);
	}

	updateGrader(userId: number, patch: Partial<CourseGrader>): void {
		if (!this.draft) return;
		this.update({
			graders: this.draft.graders.map((grader) =>
				grader.userId === userId ? { ...grader, ...patch } : grader
			)
		});
	}

	addGrader(profile: ConfiguredGraderView): void {
		if (!this.draft || this.draft.graders.some((grader) => grader.userId === profile.userId))
			return;
		this.update({
			graders: [
				...this.draft.graders,
				{
					userId: profile.userId,
					languages: [],
					feedbackTags: [],
					gradingTags: [],
					username: profile.username,
					fullName: profile.fullName,
					role: profile.role
				}
			]
		});
		this.staff = [...this.staff, profile];
	}

	removeGrader(userId: number): void {
		if (!this.draft) return;
		this.update({
			graders: this.draft.graders.filter((grader) => grader.userId !== userId)
		});
		this.staff = this.staff.filter((member) => member.userId !== userId);
	}

	applySaved(
		settings: VersionedCourseConfiguration,
		draftAtStart?: VersionedCourseConfiguration
	): void {
		const currentDraft = this.draft;
		this.settings = settings;
		this.draft =
			draftAtStart && currentDraft
				? mergeConcurrentCourseConfiguration(settings, draftAtStart, currentDraft)
				: cloneCourseSettings(settings);
		if (!draftAtStart || currentDraft === null || sameSettings(currentDraft, draftAtStart)) {
			this.suspendedTagClaims = {};
		}
	}

	discard(staff: ConfiguredGraderView[]): void {
		if (!this.settings) return;
		this.draft = cloneCourseSettings(this.settings);
		this.suspendedTagClaims = {};
		this.staff = staff;
	}
}

export function cloneCourseSettings(
	settings: VersionedCourseConfiguration
): VersionedCourseConfiguration {
	return structuredClone($state.snapshot(settings));
}

function sameSettings(
	left: VersionedCourseConfiguration,
	right: VersionedCourseConfiguration
): boolean {
	return JSON.stringify(left) === JSON.stringify(right);
}
