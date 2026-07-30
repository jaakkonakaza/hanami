import { SvelteSet } from 'svelte/reactivity';
import type { AplusUserTag } from '$lib/aplus/user-tags';
import type {
	ConfiguredGraderView,
	CourseConfigurationDiscovery,
	CourseGrader,
	SuspendedGraderTagClaims,
	VersionedCourseConfiguration
} from '../course-configuration-models';
import {
	countRemovedGraderTagClaims,
	isValidHttpUrl,
	reconcileGraderTagVisibility,
	validateCourseSlug
} from '../course-configuration-validation';
import { reconcileCopiedCourseSettings } from '../new-course-draft';

export class NewCourseDraftFieldsState {
	slug = $state('');
	name = $state('');
	languages = $state<string[]>(['en']);
	highlightLanguages = $state<string[]>([]);
	listed = $state(true);
	visibleTagSlugs = $state<string[]>([]);
	graders = $state<CourseGrader[]>([]);
	graderProfiles = $state.raw<Record<number, ConfiguredGraderView>>({});
	graderEmails = $state.raw<Record<number, string>>({});
	availableTags = $state.raw<AplusUserTag[]>([]);
	ltiLoginUrl = $state<string | null>(null);
	addEmail = $state('');
	courseConfigUrl = $state('');
	suspendedTagClaims = $state.raw<SuspendedGraderTagClaims>({});

	constructor(
		course: CourseConfigurationDiscovery,
		private readonly confirmRemovedTagClaims: (count: number) => boolean
	) {
		this.slug = defaultSlug(course);
		this.name = course.name;
	}

	get nameInvalid(): boolean {
		return !this.name.trim();
	}

	get slugValidation(): ReturnType<typeof validateCourseSlug> {
		return validateCourseSlug(this.slug);
	}

	get courseConfigUrlInvalid(): boolean {
		return !isValidHttpUrl(this.courseConfigUrl);
	}

	get fieldsValid(): boolean {
		return (
			!this.nameInvalid &&
			this.slugValidation === null &&
			this.languages.length > 0 &&
			!this.courseConfigUrlInvalid
		);
	}

	get graderLanguageOptions(): { value: string; label: string }[] {
		return this.languages.map((language) => ({ value: language, label: language }));
	}

	get visibleTags(): AplusUserTag[] {
		return this.availableTags.filter((tag) => this.visibleTagSlugs.includes(tag.slug));
	}

	updateGrader(userId: number, patch: Partial<CourseGrader>): void {
		this.graders = this.graders.map((grader) =>
			grader.userId === userId ? { ...grader, ...patch } : grader
		);
	}

	setLanguages(next: string[]): void {
		this.languages = next;
		this.graders = this.graders.map((grader) => ({
			...grader,
			languages: grader.languages.filter((language) => next.includes(language))
		}));
	}

	setVisibleTags(next: string[]): boolean {
		const removedClaims = countRemovedGraderTagClaims(this.graders, this.visibleTagSlugs, next);
		if (removedClaims > 0 && !this.confirmRemovedTagClaims(removedClaims)) return false;
		const reconciled = reconcileGraderTagVisibility(
			this.graders,
			this.visibleTagSlugs,
			next,
			this.suspendedTagClaims
		);
		this.visibleTagSlugs = next;
		this.graders = reconciled.graders;
		this.suspendedTagClaims = reconciled.suspendedClaims;
		return true;
	}

	removeGrader(userId: number): void {
		this.graders = this.graders.filter((grader) => grader.userId !== userId);
		const profiles = { ...this.graderProfiles };
		delete profiles[userId];
		this.graderProfiles = profiles;
		const emails = { ...this.graderEmails };
		delete emails[userId];
		this.graderEmails = emails;
	}

	reset(): void {
		this.languages = ['en'];
		this.highlightLanguages = [];
		this.listed = true;
		this.visibleTagSlugs = this.availableTags.map((tag) => tag.slug);
		this.graders = [];
		this.graderProfiles = {};
		this.graderEmails = {};
		this.suspendedTagClaims = {};
		this.courseConfigUrl = '';
	}

	applyTargetTags(tags: AplusUserTag[]): void {
		this.availableTags = tags;
		const knownTags = new SvelteSet(tags.map((tag) => tag.slug));
		this.visibleTagSlugs = this.visibleTagSlugs.filter((tag) => knownTags.has(tag));
		this.graders = this.graders.map((grader) => ({
			...grader,
			feedbackTags: grader.feedbackTags.filter((tag) => knownTags.has(tag)),
			gradingTags: grader.gradingTags.filter((tag) => knownTags.has(tag))
		}));
	}

	applyCopiedSettings(settings: VersionedCourseConfiguration, profiles: ConfiguredGraderView[]) {
		this.languages = [...settings.languages];
		this.highlightLanguages = [...settings.highlightLanguages];
		this.listed = settings.listed;
		this.graderProfiles = Object.fromEntries(profiles.map((profile) => [profile.userId, profile]));
		this.graderEmails = {};
		const copied = reconcileCopiedCourseSettings(
			settings,
			new SvelteSet(this.availableTags.map((tag) => tag.slug)),
			new SvelteSet(profiles.map((profile) => profile.userId))
		);
		this.visibleTagSlugs = copied.visibleTagSlugs;
		this.graders = copied.graders;
		this.suspendedTagClaims = {};
		this.courseConfigUrl = settings.courseConfigUrl ?? '';
		return copied;
	}
}

function defaultSlug(course: CourseConfigurationDiscovery): string {
	const stem = course.name
		.toLowerCase()
		.replace(/[^a-z0-9]+/g, '-')
		.replace(/^-|-$/g, '')
		.slice(0, 100);
	return /^[a-z][a-z0-9-]*$/.test(stem) ? stem : `course-${course.id}`;
}
