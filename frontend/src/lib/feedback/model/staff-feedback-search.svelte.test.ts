import { afterEach, describe, expect, it, vi } from 'vitest';
import type { StaffFeedbackServices } from './staff-feedback-services';
import { MAX_STUDENT_SEARCH_LIMIT } from '$lib/course/student-search';
import { StaffFeedbackSearchState } from './staff-feedback-search.svelte';

const student = (id: number, name: string) => ({
	id,
	username: name.toLowerCase(),
	fullName: name,
	email: `${name.toLowerCase()}@example.test`,
	studentId: String(id),
	tagSlugs: [],
	participantPageUrl: null
});

function deferred<T>() {
	let resolve!: (value: T) => void;
	const promise = new Promise<T>((complete) => (resolve = complete));
	return { promise, resolve };
}

function services(overrides: Partial<StaffFeedbackServices> = {}): StaffFeedbackServices {
	return {
		searchStudents: vi.fn(async () => ({ students: [], total: 0 })),
		loadStudentPoints: vi.fn(async () => ({ points: 0, maxPoints: 0, difficulties: [] })),
		loadDocuments: vi.fn(async () => ({ items: [], nextCursor: null })),
		deleteDocument: vi.fn(async () => ({ status: 'deleted' as const })),
		saveFilterTags: vi.fn(async () => undefined),
		...overrides
	};
}

afterEach(() => vi.useRealTimers());

describe('StaffFeedbackSearchState', () => {
	it('ignores a stale search response after a newer query starts', async () => {
		vi.useFakeTimers();
		const first = deferred<{ students: ReturnType<typeof student>[]; total: number }>();
		const second = deferred<{ students: ReturnType<typeof student>[]; total: number }>();
		const searchStudents = vi
			.fn<StaffFeedbackServices['searchStudents']>()
			.mockReturnValueOnce(first.promise)
			.mockReturnValueOnce(second.promise);
		const state = new StaffFeedbackSearchState(
			42,
			() => ['en'],
			() => 2,
			services({ searchStudents })
		);

		state.update('Ada');
		await vi.advanceTimersByTimeAsync(300);
		state.update('Grace');
		await vi.advanceTimersByTimeAsync(300);
		second.resolve({ students: [student(2, 'Grace')], total: 1 });
		await Promise.resolve();
		first.resolve({ students: [student(1, 'Ada')], total: 1 });
		await Promise.resolve();

		expect(state.results.map(({ name }) => name)).toEqual(['Grace']);
		expect(state.isSearching).toBe(false);
	});

	it('coalesces point requests while one is pending', async () => {
		const pending = deferred<{ points: number; maxPoints: number; difficulties: [] }>();
		const loadStudentPoints = vi.fn(() => pending.promise);
		const state = new StaffFeedbackSearchState(
			42,
			() => [],
			() => 1,
			services({ loadStudentPoints })
		);

		const first = state.loadPoints(7);
		const second = state.loadPoints(7);
		expect(loadStudentPoints).toHaveBeenCalledOnce();
		pending.resolve({ points: 8, maxPoints: 10, difficulties: [] });
		await Promise.all([first, second]);

		expect(state.pointsFor(7)).toMatchObject({ data: { points: 8, maxPoints: 10 } });
	});

	it('preserves prior results and exposes a retryable error when search fails', async () => {
		vi.useFakeTimers();
		const searchStudents = vi
			.fn<StaffFeedbackServices['searchStudents']>()
			.mockResolvedValueOnce({ students: [student(1, 'Ada')], total: 1 })
			.mockRejectedValueOnce(new Error('service unavailable'));
		const state = new StaffFeedbackSearchState(
			42,
			() => [],
			() => 1,
			services({ searchStudents })
		);

		state.update('Ada');
		await vi.advanceTimersByTimeAsync(300);
		expect(state.results.map(({ name }) => name)).toEqual(['Ada']);

		state.update('Grace');
		await vi.advanceTimersByTimeAsync(300);

		expect(state.results.map(({ name }) => name)).toEqual(['Ada']);
		expect(state.hasError).toBe(true);
		expect(state.isSearching).toBe(false);
	});

	it('does not pretend to load every student when the backend bulk limit is too small', async () => {
		const searchStudents = vi.fn<StaffFeedbackServices['searchStudents']>();
		const state = new StaffFeedbackSearchState(
			42,
			() => [],
			() => MAX_STUDENT_SEARCH_LIMIT + 1,
			services({ searchStudents })
		);

		await state.showAll();

		expect(searchStudents).not.toHaveBeenCalled();
		expect(state.allStudents).toBeNull();
		expect(state.loadingAll).toBe(false);
	});
});
