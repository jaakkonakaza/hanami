import { describe, expect, it, vi } from 'vitest';
import * as v from 'valibot';
import { newAnnotation } from '$lib/annotations/annotations';
import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from '$lib/review/review-files';
import { annotationToSarifResult, sarifLog, sarifLogSchema } from '$lib/annotations/sarif';
import {
	validateHanamiSarif,
	validateOfficialSarif,
	validateSarifFiles
} from '$lib/annotations/sarif-validation';

const ref: FileRef = {
	weekId: 15,
	module: 'courses/Rubyric',
	filename: 'src/Adventure.scala',
	exerciseId: 128,
	submissionId: 31
};

const loadedFile: LoadedFile = {
	kind: 'code',
	key: fileKey(ref),
	ref,
	filename: ref.filename,
	submissionTime: null,
	grade: 10,
	maxPoints: 10,
	submissionHtmlUrl: '',
	submissionTags: [],
	code: {
		paletteId: 'test',
		palette: [],
		lines: [
			{
				line: 1,
				isTemplate: false,
				tokens: [{ text: 'class Adventure', style: 0 }]
			}
		]
	},
	unchangedLines: [],
	matchesTemplate: false
};

const logWithRegion = (endColumn = 16) =>
	v.parse(
		sarifLogSchema,
		sarifLog({
			automationId: 'course/1/student/5/document/example',
			title: '',
			results: [
				annotationToSarifResult(
					fileKey(ref),
					newAnnotation(
						{ startLine: 1, startColumn: 1, endLine: 1, endColumn },
						{ contentHtml: '<p>Comment</p>' }
					)
				)
			]
		})
	);

describe('official SARIF validation', () => {
	it('rejects unknown properties at their exact JSON path', () => {
		const issue = validateOfficialSarif({
			version: '2.1.0',
			$schemawdwadawdawda: 'https://example.com/schema.json',
			runs: []
		});
		expect(issue).toEqual({
			path: '$.$schemawdwadawdawda',
			message: 'is not a recognized SARIF property'
		});
	});

	it('accepts standard fields outside Hanami storage fields', () => {
		const log = structuredClone(logWithRegion());
		log.runs[0].tool.driver.version = '1.0.0';
		expect(validateOfficialSarif(log)).toBeNull();
	});
});

describe('Hanami SARIF validation', () => {
	it('runs official SARIF validation before the Hanami profile', () => {
		const log = structuredClone(logWithRegion()) as Record<string, unknown> & {
			runs: Array<Record<string, unknown>>;
		};
		log.runs[0].notASarifProperty = true;
		expect(v.safeParse(sarifLogSchema, log).success).toBe(true);

		expect(validateHanamiSarif(log, 'course/1/student/5/document/example')).toEqual({
			valid: false,
			issue: {
				path: '$.runs[0].notASarifProperty',
				message: 'is not a recognized SARIF property'
			}
		});
	});

	it('requires the current document automation id', () => {
		const result = validateHanamiSarif(
			logWithRegion(),
			'course/1/student/5/document/another-document'
		);
		expect(result).toEqual({
			valid: false,
			issue: {
				path: '$.runs[0].automationDetails.id',
				message: 'must equal "course/1/student/5/document/another-document"'
			}
		});
	});

	it('reports profile errors after the official document is accepted', () => {
		const log = structuredClone(logWithRegion());
		log.runs[0].results[0].level = 'warning';
		const result = validateHanamiSarif(log, 'course/1/student/5/document/example');
		expect(result).toEqual({
			valid: false,
			issue: expect.objectContaining({
				path: expect.stringContaining('results[0]'),
				message: 'Result does not match the Hanami SARIF profile'
			})
		});
	});
});

describe('SARIF file validation', () => {
	it('accepts regions contained by the referenced submission file', async () => {
		const loadFile = vi.fn().mockResolvedValue(loadedFile);
		expect(await validateSarifFiles(logWithRegion(), loadFile)).toBeNull();
		expect(loadFile).toHaveBeenCalledWith(ref);
	});

	it('rejects missing files and columns outside their source line', async () => {
		await expect(
			validateSarifFiles(logWithRegion(), vi.fn().mockResolvedValue(null))
		).resolves.toEqual(expect.objectContaining({ message: 'does not exist' }));
		await expect(
			validateSarifFiles(logWithRegion(99), vi.fn().mockResolvedValue(loadedFile))
		).resolves.toEqual(
			expect.objectContaining({
				path: expect.stringContaining('.region.endColumn'),
				message: 'is outside the line'
			})
		);
	});

	it('requires region snippets to match the exact UTF-16 source selection', async () => {
		const exact = structuredClone(logWithRegion());
		const region = exact.runs[0].results[0].locations![0].physicalLocation.region!;
		region.startColumn = 7;
		region.endColumn = 16;
		region.snippet = { text: 'Adventure' };
		expect(await validateSarifFiles(exact, vi.fn().mockResolvedValue(loadedFile))).toBeNull();

		region.snippet.text = 'Xdventure';
		await expect(validateSarifFiles(exact, vi.fn().mockResolvedValue(loadedFile))).resolves.toEqual(
			{
				path: '$.runs[0].results[0].locations[0].physicalLocation.region.snippet.text',
				message: 'does not match the referenced source'
			}
		);

		const emojiFile = structuredClone(loadedFile);
		emojiFile.code.lines[0].tokens = [{ text: 'a😀b', style: 0 }];
		region.startColumn = 2;
		region.endColumn = 4;
		region.snippet.text = '😀';
		expect(await validateSarifFiles(exact, vi.fn().mockResolvedValue(emojiFile))).toBeNull();
	});

	it('requires context snippets to match complete source lines exactly', async () => {
		const exact = structuredClone(logWithRegion());
		const physical = exact.runs[0].results[0].locations![0].physicalLocation;
		physical.region = {
			startLine: 1,
			startColumn: 7,
			endLine: 1,
			endColumn: 16,
			snippet: { text: 'Adventure' }
		};
		physical.contextRegion = {
			startLine: 1,
			endLine: 1,
			snippet: { text: 'class Adventure' }
		};
		expect(v.safeParse(sarifLogSchema, exact).success).toBe(true);
		expect(await validateSarifFiles(exact, vi.fn().mockResolvedValue(loadedFile))).toBeNull();

		physical.contextRegion.snippet!.text = 'klass Adventure';
		expect(v.safeParse(sarifLogSchema, exact).success).toBe(true);
		await expect(validateSarifFiles(exact, vi.fn().mockResolvedValue(loadedFile))).resolves.toEqual(
			{
				path: '$.runs[0].results[0].locations[0].physicalLocation.contextRegion.snippet.text',
				message: 'does not match the referenced source'
			}
		);
	});

	it('rejects context that is only an alternate encoding of the same full-line region', async () => {
		const exact = structuredClone(logWithRegion());
		const physical = exact.runs[0].results[0].locations![0].physicalLocation;
		physical.region = {
			startLine: 1,
			startColumn: 1,
			endLine: 1,
			endColumn: 16,
			snippet: { text: 'class Adventure' }
		};
		physical.contextRegion = {
			startLine: 1,
			endLine: 1,
			snippet: { text: 'class Adventure' }
		};
		expect(v.safeParse(sarifLogSchema, exact).success).toBe(true);
		await expect(validateSarifFiles(exact, vi.fn().mockResolvedValue(loadedFile))).resolves.toEqual(
			{
				path: '$.runs[0].results[0].locations[0].physicalLocation.contextRegion',
				message: 'must properly contain region'
			}
		);
	});
});
