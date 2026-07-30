import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	deterministicGeneratedId,
	generatedId,
	generatedIdSchema,
	GENERATED_ID_LENGTH,
	GENERATED_ID_PATTERN,
	isGeneratedId
} from './generated-id';

const deterministicIdCases = JSON.parse(
	readFileSync(
		new URL('../../../../test-fixtures/contracts/generated-id-cases.json', import.meta.url),
		'utf8'
	)
) as { seed: string; id: string }[];

describe('generatedId', () => {
	it('creates distinct ids that follow the shared contract', () => {
		const ids = Array.from({ length: 1_000 }, generatedId);

		expect(new Set(ids)).toHaveLength(ids.length);
		expect(ids.every((id) => id.length === GENERATED_ID_LENGTH)).toBe(true);
		expect(ids.every((id) => GENERATED_ID_PATTERN.test(id))).toBe(true);
	});

	it('shares one runtime schema and type guard', () => {
		const id = generatedId();

		expect(v.parse(generatedIdSchema, id)).toBe(id);
		expect(isGeneratedId(id)).toBe(true);
		expect(isGeneratedId('../foreign')).toBe(false);
		expect(() => v.parse(generatedIdSchema, '../foreign')).toThrow();
	});

	it.each(deterministicIdCases)('maps the shared seed contract to $id', ({ seed, id }) => {
		expect(deterministicGeneratedId(seed)).toBe(id);
	});
});
