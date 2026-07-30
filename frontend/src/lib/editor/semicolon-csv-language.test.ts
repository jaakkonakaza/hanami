import { EditorState } from '@codemirror/state';
import { HighlightStyle, syntaxTree } from '@codemirror/language';
import { highlightTree, tags } from '@lezer/highlight';
import { expect, test } from 'vitest';
import { semicolonCsvLanguage } from './semicolon-csv-language';

test('highlights CSV headers, separators, and values', () => {
	const state = EditorState.create({
		doc: 'email;languages\nteacher@example.test;en,fi',
		extensions: [semicolonCsvLanguage]
	});
	const spans: { text: string; classes: string }[] = [];
	const style = HighlightStyle.define([
		{ tag: tags.propertyName, class: 'header' },
		{ tag: tags.separator, class: 'separator' },
		{ tag: tags.string, class: 'string' },
		{ tag: tags.variableName, class: 'value' }
	]);

	highlightTree(syntaxTree(state), style, (from, to, classes) => {
		spans.push({ text: state.doc.sliceString(from, to), classes });
	});

	expect(spans).toEqual(
		expect.arrayContaining([
			{ text: 'email', classes: 'header' },
			{ text: ';', classes: 'separator' },
			{ text: 'teacher@example.test', classes: 'string' },
			{ text: 'en,fi', classes: 'value' }
		])
	);
});
