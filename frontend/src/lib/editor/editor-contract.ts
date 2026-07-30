import type { Editor } from '@tiptap/core';
import type { AnnotationTone } from '$lib/annotations/models';

type EditableComment = {
	id: string;
	content: string;
	staffOnly?: boolean | null;
};

export type CommentEditorProps = {
	annotation: EditableComment;
	registerEditor: (getEditor: (() => Editor | null) | null) => void;
	deleteComment: () => void;
	allowStaffOnly?: boolean;
	onContentChange: (content: string) => void;
	onStaffOnlyChange?: (staffOnly: boolean) => void;
	onCopyLink?: () => void | Promise<void>;
	onMove?: () => void;
	onActionsOpenChange?: (open: boolean) => void;
	externalActionsOpen?: boolean;
	contentClass?: string;
	toneValue?: AnnotationTone;
	toneChoices?: readonly AnnotationTone[];
	toneMeaning?: 'grading' | 'decorative';
	onToneChange?: (tone: AnnotationTone) => void;
};
