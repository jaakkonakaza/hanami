import type {
	ConfiguredGraderView,
	VersionedCourseConfiguration
} from '../course-configuration-models';
import type { CourseRefreshJob } from './course-refresh';
import type { SaveCourseSettingsResult } from './settings-outcome';
import { cloneCourseSettings, CourseSettingsEditor } from './course-settings-editor.svelte';
import { waitForCourseRefresh } from '../course-refresh-job';
import { SvelteMap } from 'svelte/reactivity';

type CourseSettingsNotifications = {
	error: (detail?: string) => void;
	conflict: () => void;
	invalidEmail: () => void;
};

export type CourseSettingsOperationsServices = {
	delete: (
		courseId: number,
		revision: number
	) => PromiseLike<{ ok: true } | { ok: false; error: string }>;
	save: (settings: VersionedCourseConfiguration) => PromiseLike<SaveCourseSettingsResult>;
	refreshTags: (courseId: number, revision: number) => PromiseLike<CourseRefreshJob>;
	refreshTemplates: (courseId: number) => PromiseLike<CourseRefreshJob>;
	resolveGrader: (courseId: number, email: string) => PromiseLike<ConfiguredGraderView>;
};

export class CourseSettingsOperations {
	busy = $state.raw<Record<string, boolean>>({});
	phases = $state.raw<Record<string, string>>({});
	private readonly refreshControllers = new SvelteMap<string, AbortController>();

	constructor(
		private readonly editor: CourseSettingsEditor,
		private readonly services: CourseSettingsOperationsServices,
		private readonly notifications: CourseSettingsNotifications,
		private readonly refreshPageData: () => Promise<void>
	) {}

	isBusy(operation: 'grader' | 'tags' | 'templates' | 'deletion'): boolean {
		return Boolean(this.busy[operation]);
	}

	phase(operation: 'tags' | 'templates'): string | null {
		return this.phases[operation] ?? null;
	}

	async delete(): Promise<boolean> {
		const settings = this.editor.settings;
		if (!settings || this.editor.dirty) return false;
		this.setBusy('deletion', true);
		try {
			const result = await this.services.delete(settings.id, settings.revision);
			if (result.ok) return true;
			this.notifications.error(result.error);
			return false;
		} catch (error) {
			this.notifications.error(errorDetail(error));
			return false;
		} finally {
			this.setBusy('deletion', false);
		}
	}

	async save(): Promise<boolean> {
		const { settings, draft } = this.editor;
		if (!settings || !draft || !this.editor.valid) return false;
		if (!this.editor.dirty) return true;
		const draftAtStart = cloneCourseSettings(draft);
		const submitted = cloneCourseSettings({
			...draft,
			name: draft.name.trim(),
			revision: settings.revision
		});
		try {
			return (await this.applyResult(await this.services.save(submitted), draftAtStart)) !== null;
		} catch (error) {
			this.notifications.error(errorDetail(error));
			return false;
		}
	}

	async addGrader(rawEmail: string): Promise<boolean> {
		const courseId = this.editor.settings?.id;
		if (!courseId) return false;
		const email = rawEmail.trim();
		if (!email.includes('@')) {
			this.notifications.invalidEmail();
			return false;
		}
		this.setBusy('grader', true);
		try {
			const profile = await this.services.resolveGrader(courseId, email);
			this.editor.addGrader(profile);
			return true;
		} catch (error) {
			this.notifications.error(errorDetail(error));
			return false;
		} finally {
			this.setBusy('grader', false);
		}
	}

	async refreshTags(): Promise<void> {
		const settings = this.editor.settings;
		if (!settings || this.editor.dirty || this.isBusy('tags')) return;
		this.setBusy('tags', true);
		const controller = this.startRefresh('tags');
		let started = false;
		try {
			const job = await this.services.refreshTags(settings.id, settings.revision);
			started = true;
			await waitForCourseRefresh(job, (phase) => this.setPhase('tags', phase), controller.signal);
		} catch (error) {
			if (!isAbortError(error)) this.notifications.error(errorDetail(error));
		} finally {
			try {
				if (started && !controller.signal.aborted) await this.refreshPageData();
			} finally {
				if (this.finishRefresh('tags', controller)) this.setBusy('tags', false);
			}
		}
	}

	async refreshTemplates(courseId: number): Promise<void> {
		if (this.editor.dirty || this.isBusy('templates')) return;
		this.setBusy('templates', true);
		const controller = this.startRefresh('templates');
		let started = false;
		try {
			const job = await this.services.refreshTemplates(courseId);
			started = true;
			await waitForCourseRefresh(
				job,
				(phase) => this.setPhase('templates', phase),
				controller.signal
			);
		} catch (error) {
			if (!isAbortError(error)) this.notifications.error(errorDetail(error));
		} finally {
			try {
				if (started && !controller.signal.aborted) await this.refreshPageData();
			} finally {
				if (this.finishRefresh('templates', controller)) this.setBusy('templates', false);
			}
		}
	}

	close(): void {
		for (const controller of this.refreshControllers.values()) controller.abort();
		this.refreshControllers.clear();
		this.setBusy('tags', false);
		this.setBusy('templates', false);
	}

	async applyImported(settings: VersionedCourseConfiguration): Promise<void> {
		const previousServerState = this.editor.settings;
		this.editor.applySaved(settings, previousServerState ?? undefined);
		await this.refreshPageData();
	}

	private async applyResult(
		result: SaveCourseSettingsResult,
		draftAtStart?: VersionedCourseConfiguration
	): Promise<VersionedCourseConfiguration | null> {
		if (result.ok) {
			this.editor.applySaved(result.settings, draftAtStart);
			await this.refreshPageData();
			return result.settings;
		}
		if (result.conflict) {
			this.notifications.conflict();
			await this.refreshPageData();
		} else {
			this.notifications.error(result.error);
		}
		return null;
	}

	private setBusy(operation: string, value: boolean): void {
		const next = { ...this.busy };
		if (value) next[operation] = true;
		else delete next[operation];
		this.busy = next;
		if (!value && (operation === 'tags' || operation === 'templates'))
			this.setPhase(operation, null);
	}

	private setPhase(operation: 'tags' | 'templates', phase: string | null): void {
		const next = { ...this.phases };
		if (phase) next[operation] = phase;
		else delete next[operation];
		this.phases = next;
	}

	private startRefresh(operation: 'tags' | 'templates'): AbortController {
		this.refreshControllers.get(operation)?.abort();
		const controller = new AbortController();
		this.refreshControllers.set(operation, controller);
		return controller;
	}

	private finishRefresh(operation: 'tags' | 'templates', controller: AbortController): boolean {
		if (this.refreshControllers.get(operation) !== controller) return false;
		this.refreshControllers.delete(operation);
		return true;
	}
}

function errorDetail(error: unknown): string | undefined {
	return error instanceof Error ? error.message : undefined;
}

function isAbortError(error: unknown): boolean {
	return error instanceof Error && error.name === 'AbortError';
}
