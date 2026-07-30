import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { fileIdToUri, uriToFileId } from '$lib/annotations/sarif';
import {
	fileBaseId,
	fileKey,
	parseBaseId,
	parseFileKey,
	pin,
	type FileLocator,
	type FileRef
} from './file-ref';

type FileKeyContractCase = {
	name: string;
	ref: FileRef;
	baseId: string;
	key: string;
	artifactUri: string;
};

const contractCases = JSON.parse(
	readFileSync(
		new URL('../../../../../test-fixtures/contracts/file-key-cases.json', import.meta.url),
		'utf8'
	)
) as FileKeyContractCase[];

const locator: FileLocator = {
	weekId: 12,
	module: 'exercise1',
	filename: 'hello.py'
};

const ref: FileRef = pin(locator, 101, 5001);

describe('file identity', () => {
	it.each(contractCases)(
		'matches the shared $name contract',
		({ ref, baseId, key, artifactUri }) => {
			expect(fileBaseId(ref)).toBe(baseId);
			expect(fileKey(ref)).toBe(key);
			expect(parseBaseId(baseId)).toEqual({
				weekId: ref.weekId,
				module: ref.module,
				filename: ref.filename
			});
			expect(parseFileKey(key)).toEqual(ref);
			expect(fileIdToUri(key)).toBe(artifactUri);
			expect(uriToFileId(artifactUri)).toBe(key);
		}
	);

	it('is always the versioned form', () => {
		expect(fileKey(ref)).toBe('12/exercise1/hello.py@101:5001');
	});

	it('keeps the base id version-agnostic', () => {
		expect(fileBaseId(ref)).toBe('12/exercise1/hello.py');
		expect(fileBaseId(locator)).toBe('12/exercise1/hello.py');
	});

	it('encodes slash-containing modules and nested filenames without collisions', () => {
		const modulePath = pin(
			{ weekId: 12, module: 'course/modules', filename: 'src/main.ts' },
			101,
			5001
		);
		const filenamePath = pin(
			{ weekId: 12, module: 'course', filename: 'modules/src/main.ts' },
			101,
			5001
		);

		expect(fileKey(modulePath)).toBe('12/course%2Fmodules/src%2Fmain.ts@101:5001');
		expect(fileKey(filenamePath)).toBe('12/course/modules%2Fsrc%2Fmain.ts@101:5001');
		expect(fileKey(modulePath)).not.toBe(fileKey(filenamePath));
		expect(fileBaseId(modulePath)).not.toBe(fileBaseId(filenamePath));
	});
});

describe('pin', () => {
	it('builds a ref from a locator without mutating the input', () => {
		const pinned = pin(locator, 7, 8);
		expect(pinned).toEqual({ ...locator, exerciseId: 7, submissionId: 8 });
		expect('exerciseId' in locator).toBe(false);
	});

	it('overrides an exercise-narrowed locator with the given ids', () => {
		expect(pin({ ...locator, exerciseId: 99 }, 7, 8).exerciseId).toBe(7);
	});

	it('rejects invalid path segments', () => {
		expect(() => pin({ ...locator, module: 'course//module' }, 7, 8)).toThrow();
		expect(() => pin({ ...locator, filename: '../main.ts' }, 7, 8)).toThrow();
		expect(() => pin({ ...locator, filename: 'src\\main.ts' }, 7, 8)).toThrow();
	});
});

describe('parseFileKey', () => {
	it('is the exact inverse of fileKey', () => {
		expect(parseFileKey(fileKey(ref))).toEqual(ref);
		expect(fileKey(parseFileKey('12/exercise1/hello.py@101:5001'))).toBe(
			'12/exercise1/hello.py@101:5001'
		);
	});

	it('round-trips slash-containing paths, delimiters, Unicode, and percent signs', () => {
		const complex = pin(
			{
				weekId: 1,
				module: 'course/@ week',
				filename: 'src/café%#?.test.ts'
			},
			2,
			3
		);
		const key = fileKey(complex);

		expect(key).toBe('1/course%2F%40%20week/src%2Fcaf%C3%A9%25%23%3F.test.ts@2:3');
		expect(parseFileKey(key)).toEqual(complex);
		expect(parseBaseId(fileBaseId(complex))).toEqual({
			weekId: complex.weekId,
			module: complex.module,
			filename: complex.filename
		});
	});

	it('throws on keys without a version suffix', () => {
		expect(() => parseFileKey('12/exercise1/hello.py')).toThrow();
		expect(() => parseFileKey('1/mod/file@name.py')).toThrow();
		expect(() => parseFileKey('1/mod/hello.py@1:x')).toThrow();
	});

	it('throws on malformed or non-canonical keys', () => {
		expect(() => parseFileKey('garbage')).toThrow();
		expect(() => parseFileKey('1/onlymodule@1:2')).toThrow();
		expect(() => parseFileKey('abc/mod/file.py@1:2')).toThrow();
		expect(() => parseFileKey('1/mod/@1:2')).toThrow();
		expect(() => parseFileKey('/mod/file.py@1:2')).toThrow();
		expect(() => parseFileKey('1/course/modules/src/main.ts@2:3')).toThrow();
		expect(() => parseFileKey('1/mod/a@b@2:3')).toThrow();
		expect(() => parseFileKey('1/course%2fmodules/main.ts@2:3')).toThrow();
		expect(() => parseFileKey('1/%6Dod/main.ts@2:3')).toThrow();
		expect(() => parseFileKey('0/mod/file.py@1:2')).toThrow();
		expect(() => parseFileKey(`1/mod/file.py@${Number.MAX_SAFE_INTEGER + 1}:2`)).toThrow();
	});
});

describe('parseBaseId', () => {
	it('is the exact inverse of fileBaseId', () => {
		expect(parseBaseId(fileBaseId(locator))).toEqual(locator);
	});

	it('throws on malformed ids', () => {
		expect(() => parseBaseId('garbage')).toThrow();
		expect(() => parseBaseId('1/onlymodule')).toThrow();
		expect(() => parseBaseId('abc/mod/file.py')).toThrow();
		expect(() => parseBaseId('1/mod/')).toThrow();
		expect(() => parseBaseId('1/course/modules/src/main.ts')).toThrow();
		expect(() => parseBaseId('1/course%2fmodules/main.ts')).toThrow();
		expect(() => parseBaseId('1/%6Dod/main.ts')).toThrow();
		expect(() => parseBaseId('0/mod/file.py')).toThrow();
		expect(() => parseBaseId(`${Number.MAX_SAFE_INTEGER + 1}/mod/file.py`)).toThrow();
	});
});
