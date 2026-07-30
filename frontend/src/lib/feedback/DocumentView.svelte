<script lang="ts">
	import MailIcon from '@lucide/svelte/icons/mail';
	import { m } from '$lib/paraglide/messages';
	import { formatDay } from '$lib/utils/date';
	import FeedbackFileCard from './FeedbackFileCard.svelte';
	import FeedbackCommentCard from './FeedbackCommentCard.svelte';
	import type { AnnotatedFile } from '$lib/submissions/model/annotated-file';
	import {
		anchorElementId,
		annotationHostKey,
		elementWhenReady,
		parseDeepLinkAnchor
	} from '$lib/review/deep-link';
	import { scrollToElement } from '$lib/utils/scroll';
	import { onMount, untrack } from 'svelte';
	import type { Document } from '$lib/documents/schema';
	import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
	import type { LineData } from '$lib/files/highlight-model';
	import type { DownloadData, ImageData } from '$lib/files/models';
	import {
		annotationId,
		contentHtml,
		isEmptyAnnotation,
		isStaffOnly,
		startLine
	} from '$lib/annotations/annotations';
	import AnnotationRail from '$lib/annotations/AnnotationRail.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from '$lib/annotations/annotation-navigation.svelte';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';
	import { commentPlacement, EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import StudentFeedbackInspector from './ui/StudentFeedbackInspector.svelte';

	export type LoadSubmissionFiles = (input: {
		courseId: number;
		submissionId: number;
		weekId?: number;
		module?: string;
	}) => Promise<AnnotatedFile[]>;

	let {
		courseId,
		review,
		loadSubmissionFiles
	}: {
		courseId: number;
		review: { id: string; updatedAtMillis: number; doc: Document };
		loadSubmissionFiles: LoadSubmissionFiles;
	} = $props();
	const navigation = provideAnnotationNavigation(new AnnotationNavigationController());
	const userPreferences = getUserPreferencesState();
	const viewport = getViewport();
	const commentsInRail = $derived(
		commentPlacement(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES, viewport.wide) ===
			'rail'
	);

	type BlockEntry = {
		code: LineData | 'loading' | 'missing';
		kind?: 'code' | 'image' | 'download';
		image?: ImageData;
		download?: DownloadData;
	};

	const blockCode = $state<Record<string, BlockEntry>>({});
	const submissionLoads: Record<number, Promise<AnnotatedFile[]> | undefined> = {};
	const fileBlocks = $derived(
		new Map(
			review.doc.blocks
				.filter((block) => block.type === 'file')
				.map((block) => [fileKey(block.ref), block])
		)
	);
	const externalAnnotationIds = $derived(
		new Map(
			Object.entries(review.doc.fileAnnotations).map(([key, annotations]) => [
				key,
				new Set(annotations.filter((annotation) => !isStaffOnly(annotation)).map(annotationId))
			])
		)
	);
	const railEntries = $derived(
		Object.entries(review.doc.fileAnnotations).flatMap(([key, annotations]) => {
			const block = fileBlocks.get(key);
			return annotations
				.filter((annotation) => !isEmptyAnnotation(annotation) && !isStaffOnly(annotation))
				.map((annotation) => ({
					id: annotationId(annotation),
					sourceContext: `${block?.type === 'file' ? block.ref.filename : key}:${startLine(annotation)}`,
					key,
					ref: block?.type === 'file' ? block.ref : null,
					annotation
				}));
		})
	);
	const showRail = $derived(commentsInRail && railEntries.length > 0);
	const firstAnnotatedFileKey = $derived.by(() => {
		const block = review.doc.blocks.find((candidate) => {
			if (candidate.type !== 'file') return false;
			return (review.doc.fileAnnotations[fileKey(candidate.ref)]?.length ?? 0) > 0;
		});
		return block?.type === 'file' ? fileKey(block.ref) : null;
	});
	const inspectorFiles = $derived(
		review.doc.blocks.flatMap((block) => {
			if (block.type !== 'file') return [];
			const key = fileKey(block.ref);
			const commentCount = (review.doc.fileAnnotations[key] ?? []).filter(
				(annotation) => !isEmptyAnnotation(annotation) && !isStaffOnly(annotation)
			).length;
			return commentCount > 0 ? [{ key, commentCount }] : [];
		})
	);
	let activeFileKey = $state<string | undefined>(untrack(() => firstAnnotatedFileKey ?? undefined));

	function entryFor(file: AnnotatedFile): BlockEntry {
		return {
			code: file.code,
			kind: file.kind,
			image: file.image,
			download: file.download
		};
	}

	async function showFileBlock(ref: FileRef) {
		const key = fileKey(ref);
		if (blockCode[key]) return;
		blockCode[key] = { code: 'loading' };
		try {
			let load = submissionLoads[ref.submissionId];
			if (!load) {
				load = loadSubmissionFiles({
					courseId,
					submissionId: ref.submissionId,
					weekId: ref.weekId,
					module: ref.module
				});
				submissionLoads[ref.submissionId] = load;
				const release = () => {
					if (submissionLoads[ref.submissionId] === load) delete submissionLoads[ref.submissionId];
				};
				void load.then(release, release);
			}
			const files = await load;
			for (const file of files) {
				const current = blockCode[file.fileId];
				if (current === undefined || current.code === 'loading')
					blockCode[file.fileId] = entryFor(file);
			}
			if (blockCode[key]?.code === 'loading') blockCode[key] = { code: 'missing' };
		} catch {
			blockCode[key] = { code: 'missing' };
		}
	}

	async function openFromHash() {
		const anchor = parseDeepLinkAnchor(location.hash);
		if (!anchor) return;
		const elementId = anchorElementId(anchor);
		if (anchor.kind === 'file') {
			const block = fileBlocks.get(anchor.id);
			if (block?.type !== 'file') return;
			activeFileKey = anchor.id;
			await showFileBlock(block.ref);
			const cardId = `${review.id}:${anchor.id}`;
			if ((await elementWhenReady(cardId)) === null) return;
			scrollToElement(cardId, { offset: 6 });
		} else if (anchor.kind === 'annotation') {
			const key = annotationHostKey(review.doc.fileAnnotations, anchor.id);
			if (key === undefined) return;
			activeFileKey = key;
			const block = fileBlocks.get(key);
			if (block?.type === 'file') await showFileBlock(block.ref);
			const target =
				(await elementWhenReady(elementId)) !== null ? elementId : `${review.id}:${key}`;
			scrollToElement(target, { offset: 6 });
		} else {
			if ((await elementWhenReady(elementId)) === null) return;
			scrollToElement(elementId, { offset: 6 });
		}
	}

	async function openFileFromInspector(key: string) {
		const block = fileBlocks.get(key);
		if (block?.type !== 'file') return;
		activeFileKey = key;
		await showFileBlock(block.ref);
		const cardId = `${review.id}:${key}`;
		if ((await elementWhenReady(cardId)) === null) return;
		scrollToElement(cardId, { offset: 6 });
	}

	$effect(() => {
		const cleanups = railEntries.map((entry) =>
			navigation.registerSourceActivator(entry.id, async () => {
				if (entry.ref) await showFileBlock(entry.ref);
			})
		);
		return () => cleanups.forEach((cleanup) => cleanup());
	});

	onMount(() => {
		const onHashChange = () => void openFromHash();
		void openFromHash();
		window.addEventListener('hashchange', onHashChange);
		return () => window.removeEventListener('hashchange', onHashChange);
	});
</script>

{#snippet railContent(entry: (typeof railEntries)[number])}
	<div class="rounded-lg border border-surface-200-800 bg-surface-50-950 p-3 shadow-sm">
		<SanitizedHtml html={sanitizeEditorHtml(contentHtml(entry.annotation))} />
	</div>
{/snippet}

{#snippet documentPane()}
	<div class="mx-auto w-full max-w-screen-2xl p-6 md:p-10">
		<section
			class={showRail
				? 'grid min-w-0 gap-6 lg:grid-cols-[minmax(0,1fr)_25rem]'
				: 'mx-auto max-w-4xl space-y-3'}
		>
			<div class="min-w-0 space-y-3">
				<div>
					<h2 class="flex items-center gap-2 text-lg font-semibold text-surface-950-50">
						<MailIcon class="size-5 text-primary-500" />
						{review.doc.title || m.feedback_review_heading()}
					</h2>
					<p class="mt-1 text-sm text-surface-600-400">
						{formatDay(review.updatedAtMillis)}
					</p>
				</div>

				{#each review.doc.blocks as block (block.id)}
					{#if block.type === 'comment'}
						{#if block.content}
							<FeedbackCommentCard id={block.id} content={block.content} />
						{/if}
					{:else}
						{@const key = fileKey(block.ref)}
						{@const annotations = review.doc.fileAnnotations[key] ?? []}
						{#if annotations.length > 0}
							{@const entry = blockCode[key]}
							<FeedbackFileCard
								id={`${review.id}:${key}`}
								filename={block.ref.filename}
								{annotations}
								code={entry?.code}
								kind={entry?.kind}
								image={entry?.image}
								download={entry?.download}
								onShow={() => showFileBlock(block.ref)}
								externalAnnotationIds={showRail ? externalAnnotationIds.get(key) : undefined}
								onAnnotationActivate={(id) => void navigation.revealRailEntry(id)}
								highlightedAnnotationId={navigation.selectedId}
								loadImmediately={key === firstAnnotatedFileKey}
							/>
						{/if}
					{/if}
				{/each}
			</div>
			{#if showRail}
				<div class="min-w-0 border-l border-surface-200-800">
					<AnnotationRail
						label={m.students_table_comments()}
						entries={railEntries}
						content={railContent}
						class="sticky top-0 max-h-full"
					/>
				</div>
			{/if}
		</section>
	</div>
{/snippet}

<StudentFeedbackInspector
	files={inspectorFiles}
	{activeFileKey}
	onFileActivate={(key) => void openFileFromInspector(key)}
	document={documentPane}
	persistenceKey="student-feedback"
/>
