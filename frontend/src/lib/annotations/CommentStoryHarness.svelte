<script lang="ts">
	import { untrack } from 'svelte';
	import type { AnnotationTone } from '$lib/annotations/models';
	import { newAnnotation, setContentFromHtml, setStaffOnly, setTone } from './annotations';
	import Comment from './Comment.svelte';

	let {
		staffOnly = false,
		tone = 'note',
		grading = false
	}: { staffOnly?: boolean; tone?: AnnotationTone; grading?: boolean } = $props();
	const initialStaffOnly = untrack(() => staffOnly);
	const initialTone = untrack(() => tone);
	const initialGrading = untrack(() => grading);
	const annotation = $state(
		newAnnotation(
			{ startLine: 3, startColumn: 5, endLine: 4, endColumn: 18 },
			{
				id: 'CommentStory',
				contentHtml:
					'<p>The invariant is clear. Add one sentence explaining why the queue stays ordered.</p>',
				staffOnly: initialStaffOnly,
				tone: initialTone,
				categoryId: initialGrading ? 'Category0001' : null
			}
		)
	);
</script>

{#snippet categoryFooter()}
	<div class="border-t border-surface-300-700 px-3 py-2 text-xs text-surface-600-400">
		Correctness · 2 points
	</div>
{/snippet}

<div class="w-[28rem] max-w-[94vw]">
	<Comment
		{annotation}
		registerEditor={() => undefined}
		deleteComment={() => undefined}
		allowStaffOnly
		onContentChange={(content) => setContentFromHtml(annotation, content)}
		onStaffOnlyChange={(value) => setStaffOnly(annotation, value)}
		onCopyLink={() => undefined}
		onMove={() => undefined}
		toneChoices={grading ? ['good', 'note', 'improve'] : undefined}
		toneMeaning={grading ? 'grading' : 'decorative'}
		onToneChange={(value) => setTone(annotation, value)}
		extra={grading ? categoryFooter : undefined}
	/>
</div>
