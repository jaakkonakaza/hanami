import { CompletionContext } from '@codemirror/autocomplete';
import { EditorState } from '@codemirror/state';
import { describe, expect, test } from 'vitest';
import { jsonCompletionSource, type JsonCompletionSchema } from './json-completion';

const schema: JsonCompletionSchema = {
	type: 'object',
	properties: {
		listed: { type: 'boolean' },
		languages: {
			type: 'array',
			items: { type: 'string', values: ['en', 'fi'] }
		},
		templates: {
			type: 'object',
			properties: {
				automaticExtensions: { type: 'boolean' }
			}
		}
	}
};

function complete(source: string) {
	const state = EditorState.create({ doc: source });
	const result = jsonCompletionSource(schema)(new CompletionContext(state, state.doc.length, true));
	if (result instanceof Promise) throw new Error('Expected synchronous completions');
	return result;
}

describe('jsonCompletionSource', () => {
	test('suggests valid keys at the current object path', () => {
		const result = complete('{\n  "li');
		expect(result?.options.map((option) => option.label)).toContain('listed');
		expect(result?.options.find((option) => option.label === 'listed')?.apply).toBe(
			'"listed": false'
		);

		const nested = complete('{"templates": {\n  "aut');
		expect(nested?.options.map((option) => option.label)).toEqual(['automaticExtensions']);
	});

	test('suggests valid boolean and enum values', () => {
		expect(complete('{"listed": f')?.options.map((option) => option.label)).toEqual([
			'true',
			'false'
		]);
		expect(complete('{"languages": ["f')?.options.map((option) => option.label)).toEqual([
			'"en"',
			'"fi"'
		]);
	});
});
