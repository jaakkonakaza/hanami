import { describe, expect, it } from 'vitest';
import { mergeStored, persistedState } from './persisted.svelte';

const defaults = {
	view: 'module',
	sort: 'course',
	hideNoSubmissions: false
};

describe('mergeStored', () => {
	it('returns a clone of the defaults for null/absent storage', () => {
		const merged = mergeStored(defaults, null);
		expect(merged).toEqual(defaults);
		expect(merged).not.toBe(defaults);
	});

	it('merges a stored partial over the defaults', () => {
		expect(mergeStored(defaults, '{"sort":"name"}')).toEqual({
			view: 'module',
			sort: 'name',
			hideNoSubmissions: false
		});
	});

	it('tolerates malformed JSON and non-object payloads', () => {
		expect(mergeStored(defaults, '{oops')).toEqual(defaults);
		expect(mergeStored(defaults, '"just a string"')).toEqual(defaults);
		expect(mergeStored(defaults, '[1,2]')).toEqual(defaults);
		expect(mergeStored(defaults, 'null')).toEqual(defaults);
	});

	it('drops unknown keys and type-mismatched values', () => {
		expect(
			mergeStored(defaults, '{"sort":42,"hideNoSubmissions":true,"junk":"x","view":null}')
		).toEqual({
			view: 'module',
			sort: 'course',
			hideNoSubmissions: true
		});
	});
});

describe('persistedState (server side: no localStorage)', () => {
	it('uses a server-provided partial value over the defaults', () => {
		const settings = persistedState(
			'test:persisted:ssr',
			{ ...defaults },
			{
				initial: { sort: 'latest', hideNoSubmissions: true }
			}
		);
		expect(settings.value).toEqual({
			view: 'module',
			sort: 'latest',
			hideNoSubmissions: true
		});
		settings.dispose();
	});

	it('serves the defaults, mutates reactively and resets', () => {
		const settings = persistedState('test:persisted', { ...defaults });
		expect(settings.value).toEqual(defaults);
		expect(settings.isDefault).toBe(true);

		settings.value.sort = 'name';
		settings.value.hideNoSubmissions = true;
		expect(settings.value.sort).toBe('name');
		expect(settings.isDefault).toBe(false);

		settings.reset();
		expect(settings.value).toEqual(defaults);
		expect(settings.isDefault).toBe(true);
		settings.dispose();
	});

	it('keeps instances independent', () => {
		const a = persistedState('test:persisted:a', { ...defaults });
		const b = persistedState('test:persisted:b', { ...defaults });
		a.value.view = 'assignment';
		expect(b.value.view).toBe('module');
		a.dispose();
		b.dispose();
	});
});
