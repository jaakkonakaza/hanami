import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { fileKey } from '$lib/submissions/model/file-ref';
import { newAnnotation, type SourceExcerpt } from './annotations';
import {
	ANNOTATION_FINGERPRINT,
	COMMENT_FINGERPRINT,
	RULE_ANNOTATION,
	RULE_COMMENT,
	SARIF_PROPERTY_CATEGORY_ID,
	SARIF_PROPERTY_STAFF_ONLY,
	SARIF_PROPERTY_TONE,
	SARIF_SCHEMA_URL,
	annotationFromSarifResult,
	annotationToSarifResult,
	commentIdFromSarifResult,
	commentToResult,
	fileIdToUri,
	htmlToPlainText,
	messageFromSarifResult,
	sarifLog,
	sarifLogSchema
} from './sarif';

const FILE_KEY = '18/Hello/functions.py@101:5001';

const annotation = () =>
	newAnnotation(
		{ startLine: 12, startColumn: 5, endLine: 12, endColumn: 11 },
		{
			id: 'Annotate0001',
			contentHtml: '<p>Extract this into a <code>helper</code>.</p>',
			categoryId: 'Category0001',
			tone: 'improve',
			staffOnly: true,
			authorUserId: 42
		}
	);

const excerpt: SourceExcerpt = {
	firstLine: 11,
	text: 'def run():\n    return value\n',
	sourceLanguage: 'python',
	truncatedBefore: true
};

describe('annotation SARIF adapter', () => {
	it('exports valid review results without server-owned state', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation(), excerpt);
		expect(result).toMatchObject({
			ruleId: RULE_ANNOTATION,
			kind: 'review',
			level: 'none',
			message: {
				text: 'Extract this into a helper.',
				markdown: 'Extract this into a `helper`.'
			},
			fingerprints: { [ANNOTATION_FINGERPRINT]: 'Annotate0001' },
			properties: {
				[SARIF_PROPERTY_CATEGORY_ID]: 'Category0001',
				[SARIF_PROPERTY_TONE]: 'improve',
				[SARIF_PROPERTY_STAFF_ONLY]: true
			}
		});
		const physical = result.locations?.[0].physicalLocation;
		expect(physical?.region).toEqual({
			startLine: 12,
			startColumn: 5,
			endLine: 12,
			endColumn: 11,
			snippet: { text: 'return' },
			sourceLanguage: 'python'
		});
		expect(physical?.contextRegion).toEqual({
			startLine: 11,
			endLine: 13,
			snippet: { text: excerpt.text },
			sourceLanguage: 'python'
		});
		expect(JSON.stringify(result)).not.toContain('authorUserId');
		expect(
			v.safeParse(sarifLogSchema, sarifLog({ automationId: 'a', title: '', results: [result] }))
				.success
		).toBe(true);
	});

	it('round-trips native fields and imports source context separately', () => {
		const imported = annotationFromSarifResult(
			annotationToSarifResult(FILE_KEY, annotation(), excerpt)
		);
		expect(imported).toEqual({
			fileId: FILE_KEY,
			annotation: {
				id: 'Annotate0001',
				region: { startLine: 12, startColumn: 5, endLine: 12, endColumn: 11 },
				markdown: 'Extract this into a `helper`.',
				tone: 'improve',
				staffOnly: true,
				categoryId: 'Category0001'
			},
			excerpt
		});
	});

	it('omits invalid source excerpts from SARIF context', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation(), {
			...excerpt,
			text: ''
		} as SourceExcerpt);
		const physical = result.locations![0].physicalLocation;
		expect(physical.region?.snippet).toBeUndefined();
		expect(physical.contextRegion).toBeUndefined();
		expect(result.properties).not.toHaveProperty('hanami/truncatedBefore');
	});

	it.each([
		{
			name: 'empty line',
			id: 'EmptyLine001',
			region: { startLine: 2 }
		},
		{
			name: 'end of line',
			id: 'EndOfLine001',
			region: { startLine: 1, startColumn: 7 }
		}
	])('round-trips a $name selection without emitting an empty snippet', ({ id, region }) => {
		const native = newAnnotation(region, {
			id,
			contentHtml: '<p>Anchor this note here.</p>'
		});
		const sourceExcerpt: SourceExcerpt = {
			firstLine: 1,
			text: 'before\n\nafter',
			sourceLanguage: 'text'
		};
		const result = annotationToSarifResult(FILE_KEY, native, sourceExcerpt);
		const physical = result.locations![0].physicalLocation;
		expect(physical.region?.snippet).toBeUndefined();
		expect(physical.contextRegion?.snippet).toEqual({ text: sourceExcerpt.text });
		expect(
			v.safeParse(sarifLogSchema, sarifLog({ automationId: 'a', title: '', results: [result] }))
				.success
		).toBe(true);
		expect(annotationFromSarifResult(result)).toMatchObject({
			annotation: { id, region },
			excerpt: sourceExcerpt
		});
	});

	it('maps a SARIF UUID deterministically onto a native Hanami id', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation());
		delete result.fingerprints;
		result.guid = '123e4567-e89b-42d3-a456-426614174000';
		const first = annotationFromSarifResult(result)?.annotation.id;
		result.message = { text: 'A different message', markdown: 'A different **message**' };
		result.locations![0].physicalLocation.region = {
			startLine: 200,
			startColumn: 2,
			endLine: 201,
			endColumn: 4
		};
		const second = annotationFromSarifResult(result)?.annotation.id;
		result.guid = result.guid.toUpperCase();
		const upperCase = annotationFromSarifResult(result)?.annotation.id;
		expect(first).toBe(second);
		expect(first).toBe(upperCase);
		expect(first).toMatch(/^[0-9A-Za-z]{12}$/);
	});

	it('does not manufacture an identity when an imported result has none', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation());
		delete result.fingerprints;
		expect(annotationFromSarifResult(result)).toBeNull();
	});

	it('escapes literal braces and resolves SARIF message arguments', () => {
		const native = annotation();
		native.markdown = 'Use `{value}` and keep {braces}.';
		const exported = annotationToSarifResult(FILE_KEY, native);
		expect(exported.message).toEqual({
			text: 'Use {{value}} and keep {{braces}}.',
			markdown: 'Use `{{value}}` and keep {{braces}}.'
		});
		expect(messageFromSarifResult(exported)).toBe(native.markdown);
		expect(annotationFromSarifResult(exported)?.annotation.markdown).toBe(native.markdown);

		exported.message = {
			text: 'Replace {0} with {{literal}}.',
			markdown: 'Replace `{0}` with {{literal}}.',
			arguments: ['value']
		};
		expect(messageFromSarifResult(exported)).toBe('Replace `value` with {literal}.');
		expect(annotationFromSarifResult(exported)?.annotation.markdown).toBe(
			'Replace `value` with {literal}.'
		);
	});

	it('always exports a nonempty plain-text fallback and rejects empty messages', () => {
		const native = annotation();
		native.markdown = '---';
		expect(annotationToSarifResult(FILE_KEY, native).message.text).toBe('---');

		native.markdown = '   ';
		expect(() => annotationToSarifResult(FILE_KEY, native)).toThrow(
			'SARIF messages must not be empty'
		);
		expect(() => commentToResult('', { id: 'Comment00001' })).toThrow(
			'SARIF messages must not be empty'
		);
	});

	it('keeps path separators readable while escaping file-key segments', () => {
		const key = fileKey({
			weekId: 18,
			module: 'course/Hello',
			filename: 'src/functions.py',
			exerciseId: 101,
			submissionId: 5001
		});
		expect(fileIdToUri(key)).toBe('18/course%252FHello/src%252Ffunctions.py@101:5001');
	});
});

describe('Hanami SARIF profile', () => {
	it('uses one UTF-16 run and keeps comments informational', () => {
		const log = sarifLog({
			automationId: 'course/1/student/2/document/3',
			title: 'Week 1',
			sharedWithStudent: true,
			results: [
				commentToResult('Nice **work**!', { id: 'Comment00001' }),
				annotationToSarifResult(FILE_KEY, annotation())
			]
		});
		expect(log.version).toBe('2.1.0');
		expect(log.$schema).toBe(SARIF_SCHEMA_URL);
		expect(log.runs[0].columnKind).toBe('utf16CodeUnits');
		expect(log.runs[0].results.map((result) => result.ruleId)).toEqual([
			RULE_COMMENT,
			RULE_ANNOTATION
		]);
		expect(log.runs[0].results[0]).toMatchObject({
			kind: 'informational',
			level: 'none',
			fingerprints: { [COMMENT_FINGERPRINT]: 'Comment00001' }
		});
		expect(v.parse(sarifLogSchema, JSON.parse(JSON.stringify(log)))).toEqual(log);
	});

	it('requires stable comment identities and derives GUID identities deterministically', () => {
		const result = commentToResult('Comment', { id: 'Comment00001' });
		const log = sarifLog({ automationId: 'a', title: '', results: [result] });
		delete result.fingerprints;
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);

		result.guid = '123e4567-e89b-42d3-a456-426614174000';
		expect(v.safeParse(sarifLogSchema, log).success).toBe(true);
		const first = commentIdFromSarifResult(result);
		result.guid = result.guid.toUpperCase();
		expect(commentIdFromSarifResult(result)).toBe(first);
		result.message = { text: 'Changed' };
		expect(commentIdFromSarifResult(result)).toBe(first);
		expect(first).toMatch(/^[0-9A-Za-z]{12}$/);
		expect(v.safeParse(sarifLogSchema, log).success).toBe(true);

		result.fingerprints = { [COMMENT_FINGERPRINT]: 'invalid' };
		expect(commentIdFromSarifResult(result)).toBeNull();
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
	});

	it('accepts UUID versions 1 through 5 and rejects UUID version 6', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation());
		delete result.fingerprints;
		const log = sarifLog({ automationId: 'a', title: '', results: [result] });
		for (const version of [1, 2, 3, 4, 5]) {
			result.guid = `123e4567-e89b-${version}2d3-a456-426614174000`;
			expect(v.safeParse(sarifLogSchema, log).success).toBe(true);
		}
		result.guid = '123e4567-e89b-62d3-a456-426614174000';
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
	});

	it('requires contextRegion to contain region as a proper superset', () => {
		const log = sarifLog({
			automationId: 'a',
			title: '',
			results: [annotationToSarifResult(FILE_KEY, annotation(), excerpt)]
		});
		const physical = log.runs[0].results[0].locations![0].physicalLocation;

		physical.contextRegion = { ...physical.region! };
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);

		physical.contextRegion = {
			startLine: physical.region!.startLine + 1,
			endLine: physical.region!.endLine,
			snippet: { text: 'outside' }
		};
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
	});

	it('rejects invalid kind-level combinations and invalid region ordering', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation());
		const log = sarifLog({ automationId: 'a', title: '', results: [result] });
		result.level = 'warning';
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		result.level = 'none';
		result.locations![0].physicalLocation.region!.endLine = 1;
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
	});

	it('rejects unknown or invalid Hanami metadata and fingerprints', () => {
		const fresh = () => {
			const result = annotationToSarifResult(FILE_KEY, annotation());
			return {
				result,
				log: sarifLog({ automationId: 'a', title: '', results: [result] })
			};
		};

		{
			const { result, log } = fresh();
			result.properties = { ...result.properties, 'hanami/unknown': true };
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
		{
			const { result, log } = fresh();
			result.properties = { ...result.properties, [SARIF_PROPERTY_TONE]: 'critical' };
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
		{
			const { result, log } = fresh();
			result.guid = '123e4567-e89b-42d3-a456-426614174000';
			result.fingerprints = { [ANNOTATION_FINGERPRINT]: 'invalid' };
			expect(annotationFromSarifResult(result)).toBeNull();
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
		{
			const { result, log } = fresh();
			result.properties = { ...result.properties, 'vendor/metadata': { accepted: true } };
			result.fingerprints = { ...result.fingerprints, 'vendor/id': 'external' };
			expect(v.safeParse(sarifLogSchema, log).success).toBe(true);
		}
		{
			const { log } = fresh();
			(log.runs[0].properties as Record<string, unknown>)['vendor/metadata'] = {};
			expect(v.safeParse(sarifLogSchema, log).success).toBe(true);
		}
	});

	it('rejects URI indirection and invalid source-excerpt metadata', () => {
		const fresh = () => {
			const result = annotationToSarifResult(FILE_KEY, annotation());
			return {
				result,
				log: sarifLog({ automationId: 'a', title: '', results: [result] })
			};
		};
		{
			const { result, log } = fresh();
			result.locations![0].physicalLocation.artifactLocation.uriBaseId = 'SRCROOT';
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
		{
			const { result, log } = fresh();
			result.locations![0].physicalLocation.artifactLocation.index = 0;
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
		{
			const { result, log } = fresh();
			result.properties = { ...result.properties, 'hanami/truncatedBefore': false };
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
		{
			const result = annotationToSarifResult(FILE_KEY, annotation(), excerpt);
			const log = sarifLog({ automationId: 'a', title: '', results: [result] });
			result.locations![0].physicalLocation.region!.snippet = { text: 'not the selection' };
			expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
		}
	});

	it('rejects malformed placeholders during import', () => {
		const result = annotationToSarifResult(FILE_KEY, annotation());
		const log = sarifLog({ automationId: 'a', title: '', results: [result] });
		result.message = { text: 'Missing {0}', markdown: 'Missing {0}' };
		expect(messageFromSarifResult(result)).toBeNull();
		expect(annotationFromSarifResult(result)).toBeNull();
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);

		result.message = { text: 'Unmatched }', markdown: 'Unmatched }' };
		expect(v.safeParse(sarifLogSchema, log).success).toBe(false);
	});
});

describe('htmlToPlainText', () => {
	it('flattens paragraphs, lists and entities', () => {
		expect(
			htmlToPlainText('<p>Use <code>&lt;T&gt;</code> here.</p><ul><li>one</li><li>two</li></ul>')
		).toBe('Use <T> here.\n\n- one\n- two');
	});
});
