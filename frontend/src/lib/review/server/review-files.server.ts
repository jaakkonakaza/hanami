import type { Document, StoredDocument } from '$lib/documents/schema';
import { rebaseAplusUrl } from '$lib/aplus/url';
import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile, LoadFilesInput, SubmissionFilesInput } from '$lib/review/review-files';
import {
	getStaffSubmissionContent,
	loadInlineFileContent,
	type SubmissionContentBundle
} from '$lib/submissions/submission-content.server';
import type { FetchContext } from '$lib/server/backend';
import type { Course } from '$lib/course/model/course';

export const REVIEW_FILE_PRELOAD_TIMEOUT_MS = 300;
const PRELOAD_SUBMISSION_LIMIT = 4;
const PRELOAD_CONCURRENCY = 2;
const FILE_HIGHLIGHT_CONCURRENCY = 4;

function linkedAbortController(parent: AbortSignal): {
	controller: AbortController;
	dispose: () => void;
} {
	const controller = new AbortController();
	const abort = () => controller.abort(parent.reason);
	if (parent.aborted) abort();
	else parent.addEventListener('abort', abort, { once: true });
	return {
		controller,
		dispose: () => parent.removeEventListener('abort', abort)
	};
}

export type LoadedSubmission = {
	submission: Omit<SubmissionContentBundle, 'files'>;
	submissionTags: string[];
	fileCount: number;
	files: LoadedFile[];
};

async function mapConcurrent<I, O>(
	inputs: readonly I[],
	concurrency: number,
	load: (input: I) => Promise<O>
): Promise<O[]> {
	const results = new Array<O>(inputs.length);
	let next = 0;
	const workers = Array.from({ length: Math.min(concurrency, inputs.length) }, async () => {
		while (next < inputs.length) {
			const index = next++;
			results[index] = await load(inputs[index]);
		}
	});
	await Promise.all(workers);
	return results;
}

async function fetchSubmissionContent(
	ctx: FetchContext,
	courseId: number,
	input: Pick<LoadFilesInput, 'exerciseId' | 'submissionId'>,
	init?: RequestInit
): Promise<SubmissionContentBundle> {
	return await getStaffSubmissionContent(
		ctx,
		courseId,
		input.exerciseId,
		input.submissionId,
		init?.signal ?? undefined
	);
}

async function loadFilesFromContent(
	course: Course,
	aplusUrl: string,
	input: SubmissionFilesInput,
	bundle: SubmissionContentBundle,
	filenames?: ReadonlySet<string>
): Promise<LoadedFile[]> {
	const submissionHtmlUrl = rebaseAplusUrl(aplusUrl, bundle.htmlUrl);
	const files = bundle.files;
	const matchingFiles = filenames ? files.filter((file) => filenames.has(file.filename)) : files;
	const selectedFiles =
		filenames && matchingFiles.length === 0 && files.some((file) => file.downloadKind === 'ARCHIVE')
			? files
			: matchingFiles;
	return await mapConcurrent(
		selectedFiles,
		FILE_HIGHLIGHT_CONCURRENCY,
		async (file): Promise<LoadedFile> => {
			const ref: FileRef = {
				weekId: input.weekId,
				module: input.module,
				filename: file.filename,
				exerciseId: input.exerciseId,
				submissionId: input.submissionId
			};
			const content = await loadInlineFileContent(
				{
					...file,
					aplusUrl: rebaseAplusUrl(aplusUrl, file.downloadUrl ?? bundle.htmlUrl)
				},
				course.highlightLanguages
			);
			return {
				key: fileKey(ref),
				ref,
				filename: file.filename,
				submissionTime: bundle.submittedAt,
				grade: bundle.grade,
				maxPoints: bundle.maxPoints,
				submissionHtmlUrl,
				aplusFeedback: bundle.feedbackHtml,
				submissionTags: bundle.tags,
				matchesTemplate: file.matchesTemplate,
				...content
			};
		}
	);
}

export async function loadSubmission(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	input: SubmissionFilesInput,
	init?: RequestInit,
	filenames?: readonly string[]
): Promise<LoadedSubmission> {
	const content = await fetchSubmissionContent(ctx, course.id, input, init);
	const { files: _files, ...submission } = content;
	return {
		submission,
		submissionTags: content.tags,
		fileCount: content.files.length,
		files: await loadFilesFromContent(
			course,
			aplusUrl,
			input,
			content,
			filenames ? new Set(filenames) : undefined
		)
	};
}

export async function loadSubmissionFiles(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	input: SubmissionFilesInput,
	init?: RequestInit,
	filenames?: readonly string[]
): Promise<LoadedFile[]> {
	return (await loadSubmission(ctx, course, aplusUrl, input, init, filenames)).files;
}

export function documentSubmissionRefs(
	document: Document | StoredDocument,
	limit = Number.POSITIVE_INFINITY
): FileRef[] {
	const refs = new Map<string, FileRef>();
	const submissions = new Set<string>();
	for (const block of document.blocks) {
		if (block.type !== 'file') continue;
		const ref = block.ref;
		const submissionKey = `${ref.exerciseId}:${ref.submissionId}`;
		if (!submissions.has(submissionKey)) {
			if (submissions.size >= limit) continue;
			submissions.add(submissionKey);
		}
		const key = `${submissionKey}:${ref.filename}`;
		if (!refs.has(key)) {
			refs.set(key, ref);
		}
	}
	return [...refs.values()];
}

async function preloadSubmissionRefs(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	refs: readonly FileRef[],
	concurrency: number
): Promise<LoadedFile[]> {
	if (refs.length === 0) return [];
	const groups = new Map<string, FileRef[]>();
	for (const ref of refs) {
		const key = `${ref.exerciseId}:${ref.submissionId}`;
		groups.set(key, [...(groups.get(key) ?? []), ref]);
	}
	const groupedRefs = [...groups.values()];
	const results = new Array<LoadedFile[] | undefined>(groupedRefs.length);
	const work = mapConcurrent(
		groupedRefs.map((group, index) => ({ group, index })),
		concurrency,
		async ({ group, index }) => {
			if (ctx.signal.aborted) return;
			const ref = group[0];
			try {
				results[index] = await loadSubmissionFiles(
					ctx,
					course,
					aplusUrl,
					ref,
					{
						signal: ctx.signal
					},
					group.map((item) => item.filename)
				);
			} catch (error) {
				if (ctx.signal?.aborted) throw error;
				results[index] = [];
			}
		}
	);
	await work;
	return results.flatMap((files) => files ?? []);
}

export async function preloadSubmission(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	ref: FileRef
): Promise<LoadedSubmission | null> {
	const { controller, dispose } = linkedAbortController(ctx.signal);
	let timeout: ReturnType<typeof setTimeout> | undefined;
	const result = loadSubmission(ctx, course, aplusUrl, ref, { signal: controller.signal }, [
		ref.filename
	]).catch((error) => {
		if (ctx.signal?.aborted) throw error;
		return null;
	});
	const deadline = new Promise<null>((resolve) => {
		timeout = setTimeout(() => {
			controller.abort();
			resolve(null);
		}, REVIEW_FILE_PRELOAD_TIMEOUT_MS);
	});
	try {
		return await Promise.race([result, deadline]);
	} finally {
		clearTimeout(timeout);
		dispose();
	}
}

/** Keyed by `fileKey`; a file whose submission failed to load is absent rather than empty. */
export async function loadFilesByKey(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	refs: readonly FileRef[]
): Promise<ReadonlyMap<string, LoadedFile>> {
	const files = await preloadSubmissionRefs(ctx, course, aplusUrl, refs, PRELOAD_CONCURRENCY);
	return new Map(files.map((file) => [file.key, file]));
}

export async function preloadDocumentFiles(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	document: Document | StoredDocument
): Promise<LoadedFile[]> {
	const refs = documentSubmissionRefs(document, PRELOAD_SUBMISSION_LIMIT);
	return preloadSubmissionRefs(ctx, course, aplusUrl, refs, PRELOAD_CONCURRENCY);
}
