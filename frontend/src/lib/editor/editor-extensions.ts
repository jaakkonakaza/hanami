import { StarterKit } from '@tiptap/starter-kit';
import { CodeBlockLowlight } from '@tiptap/extension-code-block-lowlight';
import { Placeholder } from '@tiptap/extensions';
import { lowlight } from '$lib/utils/lowlight';
import { BlockMath, InlineMath } from './math-extension';

type EditorExtensionsOptions = {
	disableLocalHistory: boolean;
	mathSourceLabel: string;
	placeholder: string;
};

export function commentEditorExtensions(options: EditorExtensionsOptions) {
	return [
		StarterKit.configure({
			codeBlock: false,
			link: {
				openOnClick: false,
				HTMLAttributes: { rel: 'noopener noreferrer' }
			},
			trailingNode: false,
			...(options.disableLocalHistory ? { undoRedo: false as const } : {})
		}),
		CodeBlockLowlight.configure({ lowlight }),
		InlineMath.configure({ sourceLabel: options.mathSourceLabel }),
		BlockMath.configure({ sourceLabel: options.mathSourceLabel }),
		Placeholder.configure({
			placeholder: ({ node }) =>
				node.type.name === 'heading' ? '#'.repeat(node.attrs.level) : options.placeholder,
			showOnlyCurrent: false
		})
	];
}
