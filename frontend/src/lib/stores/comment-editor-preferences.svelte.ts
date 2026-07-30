import { createContext } from 'svelte';

export class CommentEditorPreferences {
	markdownMode = $state(false);

	constructor(markdownMode = false) {
		this.markdownMode = markdownMode;
	}
}

const [getCommentEditorPreferences, setCommentEditorPreferences] =
	createContext<CommentEditorPreferences>();

export function createCommentEditorPreferences(markdownMode = false): CommentEditorPreferences {
	return setCommentEditorPreferences(new CommentEditorPreferences(markdownMode));
}

export function useCommentEditorPreferences(): CommentEditorPreferences {
	try {
		return getCommentEditorPreferences();
	} catch {
		return new CommentEditorPreferences();
	}
}
