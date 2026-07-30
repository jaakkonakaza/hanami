<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { newAnnotation } from '$lib/annotations/annotations';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import EmailDialog, { type PreviewEmail, type SendEmail } from './EmailDialog.svelte';
	import { ThemeState, setThemeState } from '$lib/stores/theme.svelte';

	setThemeState(new ThemeState());

	let { variant = 'preview' }: { variant?: 'preview' | 'preview-error' | 'conflict' | 'orphaned' } =
		$props();
	const selectedVariant = untrack(() => variant);
	const orphanKey = '1/project/removed.py@101:4999';
	const review = new ReviewState({
		courseId: 7,
		studentId: '42',
		lang: 'en',
		documentId: 'review-1',
		updatedAtMillis: Date.UTC(2026, 6, 17),
		openSource: 'blocks',
		document: {
			studentId: '42',
			title: 'Final project feedback',
			sharedWithStudent: false,
			blocks: [
				{
					type: 'comment',
					id: 'summary',
					content: '<p>Your solution is clear and handles the central cases.</p>'
				}
			],
			fileAnnotations:
				selectedVariant === 'orphaned'
					? {
							[orphanKey]: [
								newAnnotation(
									{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 4 },
									{ id: 'OrphanNote01', contentHtml: '<p>Orphaned comment</p>' }
								)
							]
						}
					: {}
		},
		loadFiles: async () => [],
		saveDocument: async () => ({
			success: true,
			documentId: 'review-1',
			updatedAtMillis: Date.UTC(2026, 6, 17)
		})
	});
	if (selectedVariant === 'conflict') review.markConflict();
	const previewEmail: PreviewEmail = async () => {
		if (selectedVariant === 'preview-error') throw new Error('Preview service unavailable');
		return {
			status: 'ready',
			subject: 'Final project feedback',
			html: `<!doctype html><html lang="en"><body style="font-family: sans-serif; padding: 2rem; color: #252633"><h1>Final project feedback</h1><p>Your solution is clear and handles the central cases.</p><p><strong>Grade: 9/10</strong></p></body></html>`
		};
	};
	const sendEmail: SendEmail = async () => ({
		status: 'sent',
		recipients: ['student@example.com'],
		updatedAtMillis: Date.UTC(2026, 6, 17)
	});
	onDestroy(() => review.dispose());
</script>

<EmailDialog
	{review}
	{previewEmail}
	{sendEmail}
	onClose={() => undefined}
	onreload={() => undefined}
/>
