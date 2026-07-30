import { describe, expect, it, vi } from 'vitest';
import {
	codeQuestionPageData,
	requireCodeQuestionDetail
} from '$lib/code-questions/server/code-question-page.server';
import { testFetchContext } from '$lib/server/test-fixtures';
import { WorkCapacityError } from '$lib/server/work-limiter';

const service = vi.hoisted(() => ({
	detail: vi.fn(),
	file: vi.fn()
}));

vi.mock('$lib/code-questions/server/code-question-service.server', () => ({
	codeQuestionService: {
		detail: service.detail,
		file: service.file
	}
}));

describe('code-question page load', () => {
	it('renders an expected 404 when the request is missing or expired', () => {
		expect(() => requireCodeQuestionDetail(null)).toThrow(expect.objectContaining({ status: 404 }));
	});

	it('preloads the first file for server rendering', async () => {
		const id = 'Ab3dEf6hIj9K';
		const courseId = 1;
		const context = testFetchContext(async () => {
			throw new Error('The mocked code-question service should handle this request');
		});
		const detail = {
			summary: { id },
			files: [{ id, path: 'main.py', byteSize: 4, lineCount: 1 }],
			questions: [],
			editable: true
		};
		const initialFile = {
			id,
			path: 'main.py',
			lines: {
				paletteId: 'test',
				palette: [],
				lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'pass', style: 0 }] }]
			}
		};
		service.detail.mockResolvedValueOnce(detail);
		service.file.mockResolvedValueOnce(initialFile);

		const result = await codeQuestionPageData(context, courseId, id);

		expect(service.detail).toHaveBeenCalledWith(context, courseId, id);
		expect(service.file).toHaveBeenCalledWith({ courseId, requestId: id, fileId: id }, context);
		expect(result.detail).toEqual(detail);
		await expect(result.initialFile).resolves.toEqual(initialFile);
	});

	it('renders the workspace without an SSR preload when highlighting is at capacity', async () => {
		const id = 'Ab3dEf6hIj9K';
		const context = testFetchContext(async () => {
			throw new Error('The mocked code-question service should handle this request');
		});
		const detail = {
			summary: { id },
			files: [{ id, path: 'main.py', byteSize: 4, lineCount: 1 }],
			questions: [],
			editable: true
		};
		service.detail.mockResolvedValueOnce(detail);
		service.file.mockRejectedValueOnce(new WorkCapacityError());

		const result = await codeQuestionPageData(context, 1, id);
		expect(result.detail).toEqual(detail);
		await expect(result.initialFile).resolves.toBeNull();
	});
});
