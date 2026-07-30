import { fileKey } from '$lib/submissions/model/file-ref';
import type { FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from '$lib/review/review-files';
import type { GradingQueueEntry, ExerciseScope } from '$lib/grading/queue';
import type { SubmissionMeta } from '$lib/grading/model/submission';
import type { InitialGradingStudent } from '$lib/grading/workspace';
import type { AssessmentRow } from '$lib/grading/assessment-schema';

type GradingContentReview = {
	openKeys: { add: (key: string) => unknown };
	cache: { set: (key: string, file: LoadedFile) => unknown };
	prefetch: (refs: FileRef[]) => void;
};

type GradingContentAssessment = {
	seed: (assessment: AssessmentRow | null, lockedByOtherGrader: boolean) => void;
};

type StudentResult = Exclude<
	InitialGradingStudent,
	null | { status: 'loading' } | { status: 'error' }
>['data'] & {
	initialFiles: Exclude<
		InitialGradingStudent,
		null | { status: 'loading' } | { status: 'error' }
	>['initialFiles'];
};

type GradingStudentContentOptions = {
	initial: InitialGradingStudent | null;
	entry: GradingQueueEntry;
	scope: ExerciseScope;
	exerciseId: number;
	review: GradingContentReview;
	assessment: GradingContentAssessment;
	load: () => Promise<StudentResult>;
};

export class GradingStudentContent {
	readonly #options: GradingStudentContentOptions;
	#active = true;
	#prefetched = false;
	#loadFlight: Promise<void> | null = null;
	loadState = $state<'loading' | 'ready' | 'error'>('loading');
	submission = $state<SubmissionMeta | null>(null);

	constructor(options: GradingStudentContentOptions) {
		this.#options = options;
		this.loadState = options.initial?.status ?? 'loading';
		this.submission = options.initial?.status === 'ready' ? options.initial.data.submission : null;
		if (options.initial?.status !== 'ready') return;
		options.assessment.seed(
			options.initial.data.assessment,
			options.initial.data.lockedByOtherGrader
		);
		for (const file of options.initial.initialFiles) options.review.openKeys.add(file.key);
		this.#openKnownSubmissionFiles();
	}

	prefetch(): void {
		if (!this.#active || this.#prefetched) return;
		const refs = this.#knownSubmissionFiles();
		if (refs.length === 0) return;
		this.#prefetched = true;
		this.#options.review.prefetch(refs);
	}

	load(): Promise<void> {
		if (!this.#active) return Promise.resolve();
		if (this.#loadFlight) return this.#loadFlight;
		this.#loadFlight = this.#load();
		return this.#loadFlight;
	}

	async #load(): Promise<void> {
		this.loadState = 'loading';
		try {
			const result = await this.#options.load();
			if (!this.#active) return;
			this.submission = result.submission;
			this.#options.assessment.seed(result.assessment, result.lockedByOtherGrader);
			for (const file of result.initialFiles) {
				this.#options.review.cache.set(file.key, file);
				this.#options.review.openKeys.add(file.key);
			}
			this.#openKnownSubmissionFiles();
			this.prefetch();
			this.loadState = 'ready';
		} catch {
			if (this.#active) this.loadState = 'error';
		} finally {
			this.#loadFlight = null;
		}
	}

	dispose(): void {
		this.#active = false;
	}

	#openKnownSubmissionFiles(): void {
		const { review } = this.#options;
		for (const ref of this.#knownSubmissionFiles()) review.openKeys.add(fileKey(ref));
	}

	#knownSubmissionFiles(): FileRef[] {
		const { entry, scope, exerciseId } = this.#options;
		const submissionId = entry.submissionId;
		if (submissionId === null) return [];
		return scope.submittableFileNames
			.filter((filename) => !filename.toLowerCase().endsWith('.zip'))
			.map((filename) => ({
				weekId: scope.weekId,
				module: scope.module,
				filename,
				exerciseId,
				submissionId
			}));
	}
}
