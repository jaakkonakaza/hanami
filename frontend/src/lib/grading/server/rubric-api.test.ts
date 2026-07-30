import { describe, expect, it } from 'vitest';
import {
	deleteRubric,
	getRubric,
	listRubricExerciseCatalog,
	saveRubric
} from './rubric-api.server';
import { testFetchContext } from '$lib/server/test-fixtures';
import type { Rubric } from '$lib/grading/rubric-model';

const context = (response: Response) => testFetchContext(async () => response, 'session-id');
const rubric: Rubric = {
	title: 'Review',
	type: 'points',
	aggregation: 'sum',
	outputMaxPoints: null,
	columns: [],
	categories: [
		{
			id: 'Category0001',
			title: { en: 'Quality' },
			maxPoints: 5,
			phrases: [],
			levels: []
		}
	]
};

describe('getRubric', () => {
	it('returns null only when the rubric does not exist', async () => {
		await expect(
			getRubric(context(new Response(null, { status: 404 })), 1, 128)
		).resolves.toBeNull();
	});

	it('propagates backend failures instead of opening a blank rubric', async () => {
		await expect(
			getRubric(
				context(
					Response.json(
						{ code: 'service_unavailable', detail: 'database offline' },
						{ status: 503 }
					)
				),
				1,
				128
			)
		).rejects.toMatchObject({
			status: 503,
			body: { code: 'service_unavailable', detail: 'database offline' }
		});
	});

	it('returns the owned rubric with its strong revision', async () => {
		await expect(
			getRubric(context(Response.json(rubric, { headers: { ETag: '"42"' } })), 1, 128)
		).resolves.toEqual({ rubric, revision: 42 });
	});

	it('rejects a rubric response without a strong revision', async () => {
		await expect(getRubric(context(Response.json(rubric)), 1, 128)).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response' }
		});
	});
});

describe('listRubricExerciseCatalog', () => {
	it('requests the authorized course catalog in the selected language', async () => {
		let requestedUrl: URL | undefined;
		const ctx = testFetchContext(async (request) => {
			requestedUrl = new URL(request instanceof Request ? request.url : String(request));
			return Response.json({ exercises: [] });
		}, 'session-id');

		await listRubricExerciseCatalog(ctx, 42, 'fi');

		expect(requestedUrl?.pathname).toBe('/internal/frontend/courses/42/rubric-exercises');
		expect(requestedUrl?.searchParams.get('lang')).toBe('fi');
	});

	it('preserves exact order, localizes names and retains nullable rubric membership', async () => {
		const summary = {
			exerciseId: 100,
			title: 'Review',
			maxTotal: 10,
			revision: 7,
			updatedAtMillis: 1_752_600_000_000,
			type: 'points',
			aggregation: 'sum'
		};
		const catalog = {
			exercises: [
				{
					exerciseId: 100,
					name: '|en:Hello|fi:Terve|',
					weekName: '|en:Week 1|fi:Kierros 1|',
					maxPoints: 10,
					rubric: summary
				},
				{
					exerciseId: 101,
					name: 'Plain name',
					weekName: 'Week 1',
					maxPoints: 20,
					rubric: null
				}
			]
		};

		await expect(
			listRubricExerciseCatalog(context(Response.json(catalog)), 1, 'en')
		).resolves.toEqual([
			{
				id: 100,
				name: { en: 'Hello', fi: 'Terve' },
				weekName: { en: 'Week 1', fi: 'Kierros 1' },
				maxPoints: 10,
				rubric: summary
			},
			{
				id: 101,
				name: { en: 'Plain name', fi: 'Plain name' },
				weekName: { en: 'Week 1', fi: 'Week 1' },
				maxPoints: 20,
				rubric: null
			}
		]);
	});

	it('rejects malformed exercise fields', async () => {
		await expect(
			listRubricExerciseCatalog(
				context(
					Response.json({
						exercises: [
							{
								exerciseId: 1,
								name: 'Exercise',
								weekName: 'Week',
								maxPoints: -1,
								rubric: null
							}
						]
					})
				),
				1,
				'en'
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('rejects a rubric summary attached to another exercise', async () => {
		await expect(
			listRubricExerciseCatalog(
				context(
					Response.json({
						exercises: [
							{
								exerciseId: 1,
								name: 'Exercise',
								weekName: 'Week',
								maxPoints: 10,
								rubric: {
									exerciseId: 2,
									title: 'Wrong exercise',
									maxTotal: 10,
									revision: 1,
									updatedAtMillis: 1,
									type: 'points'
								}
							}
						]
					})
				),
				1,
				'en'
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});
});

describe('saveRubric', () => {
	it.each([
		{ revision: null, name: 'create', header: 'if-none-match', value: '*' },
		{ revision: 41, name: 'update', header: 'if-match', value: '"41"' }
	])('sends the $name precondition and returns the next revision', async (testCase) => {
		let requestHeaders: Headers | undefined;
		const ctx = testFetchContext(async (_input, init) => {
			requestHeaders = new Headers(init?.headers);
			return new Response(null, { status: 204, headers: { ETag: '"42"' } });
		}, 'session-id');

		await expect(saveRubric(ctx, 1, 128, rubric, testCase.revision)).resolves.toEqual({
			ok: true,
			revision: 42
		});
		expect(requestHeaders?.get(testCase.header)).toBe(testCase.value);
	});

	it('surfaces a stale write as a typed failure', async () => {
		await expect(
			saveRubric(
				context(Response.json({ code: 'precondition_failed' }, { status: 412 })),
				1,
				128,
				rubric,
				41
			)
		).resolves.toMatchObject({
			ok: false,
			detail: 'precondition_failed',
			failure: { status: 412, code: 'precondition_failed' }
		});
	});
});

describe('deleteRubric', () => {
	it('surfaces a rejected delete so callers do not navigate away', async () => {
		await expect(
			deleteRubric(
				context(
					Response.json({ code: 'rubric_in_use', detail: 'rubric is in use' }, { status: 409 })
				),
				1,
				128,
				41
			)
		).resolves.toEqual({
			ok: false,
			detail: 'rubric is in use',
			failure: {
				status: 409,
				code: 'rubric_in_use',
				detail: 'rubric is in use',
				requestId: undefined,
				fieldErrors: undefined
			}
		});
	});

	it('reports a successful delete', async () => {
		await expect(
			deleteRubric(context(new Response(null, { status: 204 })), 1, 128, 41)
		).resolves.toEqual({ ok: true });
	});

	it('sends the current revision when deleting', async () => {
		let requestHeaders: Headers | undefined;
		const ctx = testFetchContext(async (_input, init) => {
			requestHeaders = new Headers(init?.headers);
			return new Response(null, { status: 204 });
		}, 'session-id');

		await deleteRubric(ctx, 1, 128, 41);
		expect(requestHeaders?.get('if-match')).toBe('"41"');
	});
});
