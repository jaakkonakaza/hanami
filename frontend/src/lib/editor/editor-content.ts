import { cn } from '$lib/utils/tailwind';

export function commentEditorContentClass(contentClass?: string): string {
	return cn(
		'm-0 prose prose-sm w-full max-w-none px-5 py-[var(--comment-editor-padding-block,1rem)] focus:outline-none dark:prose-invert',
		contentClass
	);
}
