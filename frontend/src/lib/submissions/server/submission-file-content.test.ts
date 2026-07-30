import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	loadInlineFileContent,
	submissionContentBundleSchema
} from './submission-file-content.server';

describe('submission content response boundary', () => {
	it('accepts zero-based unchanged lines and rejects invalid response semantics', () => {
		const file = {
			filename: 'main.py',
			preview: 'INLINE',
			contentBase64: '',
			downloadUrl: null,
			downloadKind: null,
			previewReason: null,
			unchangedLines: [0],
			matchesTemplate: false
		};
		const bundle = {
			id: 1,
			exerciseId: 2,
			maxPoints: 10,
			status: 'ready',
			grade: 5,
			submittedAt: null,
			submitterIds: [3],
			htmlUrl: 'https://plus.example/submissions/1',
			feedbackHtml: '',
			tags: [],
			files: [file]
		};

		expect(() => v.parse(submissionContentBundleSchema, bundle)).not.toThrow();
		for (const invalid of [
			{ ...bundle, grade: 11 },
			{ ...bundle, status: 'complete' },
			{ ...bundle, submitterIds: [3, 3] },
			{ ...bundle, tags: ['duplicate', 'duplicate'] },
			{ ...bundle, files: [file, { ...file }] },
			{
				...bundle,
				files: [{ ...file, unchangedLines: [Number.MAX_SAFE_INTEGER + 1] }]
			},
			{ ...bundle, files: [{ ...file, contentBase64: 'not-base64' }] }
		]) {
			expect(() => v.parse(submissionContentBundleSchema, invalid)).toThrow();
		}
	});

	it('requires canonical default-valued file fields', () => {
		const withoutMatchesTemplate = {
			filename: 'main.py',
			preview: 'INLINE',
			contentBase64: '',
			downloadUrl: null,
			downloadKind: null,
			previewReason: null,
			unchangedLines: []
		};
		const bundle = {
			id: 1,
			exerciseId: 2,
			maxPoints: 10,
			status: 'ready',
			grade: 5,
			submittedAt: null,
			submitterIds: [3],
			htmlUrl: 'https://plus.example/submissions/1',
			feedbackHtml: '',
			tags: [],
			files: [withoutMatchesTemplate]
		};

		expect(() => v.parse(submissionContentBundleSchema, bundle)).toThrow();
	});
});

describe('loadInlineFileContent', () => {
	it('reuses highlighted content for the same source and unchanged lines', async () => {
		const file = {
			filename: 'cached-example.py',
			preview: 'INLINE' as const,
			contentBase64: Buffer.from('print("cached")\n').toString('base64'),
			downloadUrl: 'https://aplus.example/submission.py',
			downloadKind: 'FILE' as const,
			previewReason: null,
			unchangedLines: [1],
			matchesTemplate: false,
			aplusUrl: 'https://aplus.example/submission.py'
		};

		const first = await loadInlineFileContent(file, ['python']);
		const second = await loadInlineFileContent(file, ['python']);
		const differentLines = await loadInlineFileContent({ ...file, unchangedLines: [] }, ['python']);

		expect(second).toBe(first);
		expect(differentLines).not.toBe(first);
	});

	it('separates plaintext and highlighted cache entries', async () => {
		const file = {
			filename: 'setting.py',
			preview: 'INLINE' as const,
			contentBase64: Buffer.from('print("setting")\n').toString('base64'),
			downloadUrl: 'https://aplus.example/setting.py',
			downloadKind: 'FILE' as const,
			previewReason: null,
			unchangedLines: [],
			matchesTemplate: false,
			aplusUrl: 'https://aplus.example/setting.py'
		};

		const plain = await loadInlineFileContent(file, []);
		const highlighted = await loadInlineFileContent(file, ['python']);

		expect(highlighted).not.toBe(plain);
		expect(highlighted.code.palette.some((style) => style.colorLight)).toBe(true);
	});

	it('returns download metadata without decoding unavailable content', async () => {
		const content = await loadInlineFileContent(
			{
				filename: 'large.zip/solution.py',
				preview: 'DOWNLOAD_ONLY',
				contentBase64: null,
				downloadUrl: 'https://aplus.example/submission.zip',
				downloadKind: 'ARCHIVE',
				previewReason: 'TOO_LARGE',
				unchangedLines: [],
				matchesTemplate: false,
				aplusUrl: 'https://aplus.example/submission.zip'
			},
			[]
		);

		expect(content).toEqual({
			code: { paletteId: '0', palette: [], lines: [] },
			unchangedLines: [],
			kind: 'download',
			download: { aplusUrl: 'https://aplus.example/submission.zip', source: 'archive' }
		});
	});

	it('derives the inline image media type from the validated filename', async () => {
		const file = {
			filename: 'preview.png',
			preview: 'INLINE' as const,
			contentBase64: Buffer.from('<script>alert(1)</script>').toString('base64'),
			downloadUrl: null,
			downloadKind: null,
			previewReason: null,
			unchangedLines: [],
			matchesTemplate: false,
			aplusUrl: 'https://aplus.example/preview.png'
		};

		const content = await loadInlineFileContent(file, []);

		expect(content.image?.dataUrl).toMatch(/^data:image\/png;base64,/);
	});
});
