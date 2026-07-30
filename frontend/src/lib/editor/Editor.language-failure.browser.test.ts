import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import type { Editor as TiptapEditor } from '@tiptap/core';

vi.mock('$lib/utils/lowlight', async (importOriginal) => ({
	...(await importOriginal<typeof import('$lib/utils/lowlight')>()),
	loadLowlightLanguages: vi.fn(() => Promise.reject(new Error('grammar unavailable')))
}));

import Editor from './Editor.svelte';

test('mounts the rich editor when syntax grammars cannot be loaded', async () => {
	let getEditor: (() => TiptapEditor | null) | null = null;
	await render(Editor, {
		props: {
			annotation: { id: 'grammar-failure', content: '<p>Still editable</p>' },
			registerEditor: (next) => (getEditor = next),
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	await vi.waitFor(() => expect(getEditor?.()).not.toBeNull());
	expect(document.querySelector('#annotation-editor-grammar-failure')?.textContent).toBe(
		'Still editable'
	);
});
