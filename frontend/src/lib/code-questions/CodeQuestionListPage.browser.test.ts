import { expect, test, vi } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import CodeQuestionListPage from './CodeQuestionListPage.svelte';
import { deleteCodeQuestion, loadCodeQuestionPage } from './code-questions.remote';
import { goto } from '$app/navigation';
import type { Course } from '$lib/course/model/course';
import type { CodeQuestionList } from './model';

vi.mock(import('$app/navigation'), () => ({ goto: vi.fn() }));

vi.mock(import('./code-questions.remote'), () => ({
	deleteCodeQuestion: Object.assign(vi.fn(), { pending: 0 }),
	loadCodeQuestionPage: vi.fn()
}));

const course = {
	id: 1,
	slug: 'programming',
	name: 'Programming',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'STUDENT',
	available: true
} satisfies Course;

function list(title: string): CodeQuestionList {
	return {
		nextCursor: null,
		items: [
			{
				id: 'Ab3dEf6hIj9K',
				studentUserId: 12,
				studentUsername: 'student',
				studentName: 'Student',
				participantPageUrl: null,
				title,
				fileCount: 1,
				questionCount: 2,
				contentBytes: 3,
				createdAtMillis: 1,
				updatedAtMillis: 1,
				expiresAtMillis: Date.UTC(2030, 0, 1)
			}
		]
	};
}

test('replaces local list state when route data changes without remounting the course', async () => {
	const view = await render(CodeQuestionListPage, {
		props: {
			course,
			list: list('First question'),
			aplusUrl: 'https://plus.example'
		}
	});
	await expect.element(page.getByText('First question')).toBeInTheDocument();

	await view.rerender({
		course,
		list: list('Second question'),
		aplusUrl: 'https://plus.example'
	});

	await expect.element(page.getByText('Second question')).toBeInTheDocument();
	await expect.element(page.getByText('First question')).not.toBeInTheDocument();
});

test('staff table uses sortable headers and keeps the A+ profile in the row actions', async () => {
	await page.viewport(1092, 730);
	const staffCourse = { ...course, role: 'ASSISTANT' as const };
	const staffList = list('Question');
	vi.mocked(loadCodeQuestionPage).mockResolvedValue({
		items: staffList.items,
		nextCursor: null
	});
	staffList.items[0]!.participantPageUrl = 'http://plus:8000/participants/12';
	await render(CodeQuestionListPage, {
		props: {
			course: staffCourse,
			list: staffList,
			aplusUrl: 'https://plus.example'
		}
	});

	const actionsButton = page.getByRole('button', { name: 'Actions' });
	await actionsButton.click();
	await expect
		.element(page.getByRole('menuitem', { name: 'Open A+ profile' }))
		.toHaveAttribute('href', 'https://plus.example/participants/12');
	await actionsButton.click();
	const questionHeader = page.getByRole('button', {
		name: 'Question',
		exact: true
	});
	const expiresHeader = page.getByRole('button', { name: 'Expires' });
	await expect.element(questionHeader).toBeInTheDocument();
	await expect.element(expiresHeader).toBeInTheDocument();
	const headerCells = document.querySelectorAll('thead tr:last-child th');
	const rowCells = document.querySelectorAll('tbody tr:first-child td');
	expect(headerCells[4]).toHaveTextContent('Created');
	expect(headerCells[6]!.querySelector('svg')).toBeNull();
	const studentName = rowCells[0]!.querySelector(':scope > div > span')!;
	const studentAvatar = rowCells[0]!.querySelector(':scope > div')!.firstElementChild!;
	expect(getComputedStyle(studentName).display).toBe('block');
	expect(getComputedStyle(studentName).fontWeight).toBe('400');
	expect(getComputedStyle(studentAvatar).display).toBe('none');
	expect(studentName.scrollWidth).toBeLessThanOrEqual(studentName.clientWidth);
	expect(getComputedStyle(rowCells[1]!.querySelector('a')!).fontWeight).toBe('400');
	expect(questionHeader.element().closest('th')).toHaveAttribute('aria-sort', 'none');
	expect(expiresHeader.element().closest('th')).toHaveAttribute('aria-sort', 'ascending');
	await questionHeader.click();
	await vi.waitFor(() =>
		expect(loadCodeQuestionPage).toHaveBeenCalledWith({
			courseId: 1,
			sort: 'question',
			direction: 'asc'
		})
	);
	expect(questionHeader.element().closest('th')).toHaveAttribute('aria-sort', 'ascending');
	await expect.element(page.getByText('Actions')).toHaveClass('sr-only');
	await expect.element(page.getByText('@student')).not.toBeInTheDocument();
	await expect
		.element(page.getByRole('heading', { name: 'Code questions' }))
		.toHaveClass('sr-only');
	await expect
		.element(page.getByText('Active code questions from students in this course.'))
		.not.toBeInTheDocument();
});

test('staff can search by student name and question title', async () => {
	await page.viewport(1280, 800);
	const staffCourse = { ...course, role: 'ASSISTANT' as const };
	const staffList = list('Retry boundary');
	staffList.items[0]!.studentName = 'Alice Assistant';
	const second = {
		...staffList.items[0]!,
		id: 'Cd4eFg7hIj0K',
		studentUserId: 13,
		studentUsername: 'bella',
		studentName: 'Bella Builder',
		title: 'State transition'
	};
	staffList.items.push(second);
	vi.mocked(loadCodeQuestionPage)
		.mockResolvedValueOnce({ items: [second], nextCursor: null })
		.mockResolvedValueOnce({ items: [staffList.items[0]!], nextCursor: null });

	await render(CodeQuestionListPage, {
		props: { course: staffCourse, list: staffList }
	});

	const search = page.getByRole('searchbox', {
		name: 'Search students or question titles'
	});
	await search.fill('Bella');
	await vi.waitFor(() =>
		expect(loadCodeQuestionPage).toHaveBeenCalledWith({
			courseId: course.id,
			search: 'Bella',
			sort: 'expires',
			direction: 'asc'
		})
	);
	await expect
		.element(page.getByRole('link', { name: 'State transition', exact: true }))
		.toBeInTheDocument();
	await expect.element(page.getByText('Retry boundary')).not.toBeInTheDocument();

	await search.fill('retry');
	await vi.waitFor(() =>
		expect(loadCodeQuestionPage).toHaveBeenCalledWith({
			courseId: course.id,
			search: 'retry',
			sort: 'expires',
			direction: 'asc'
		})
	);
	await expect
		.element(page.getByRole('link', { name: 'Retry boundary', exact: true }))
		.toBeInTheDocument();
	await expect.element(page.getByText('State transition')).not.toBeInTheDocument();
});

test('staff table compresses labels and student identity without overflowing at tablet width', async () => {
	await page.viewport(896, 657);
	const staffCourse = { ...course, role: 'ASSISTANT' as const };
	const staffList = list('A question title that needs room to wrap on a narrow screen');
	staffList.items[0]!.participantPageUrl = 'http://plus:8000/participants/12';
	await render(CodeQuestionListPage, {
		props: {
			course: staffCourse,
			list: staffList,
			aplusUrl: 'https://plus.example'
		}
	});

	const table = document.querySelector('table');
	expect(table).not.toBeNull();
	expect(getComputedStyle(table!).display).toBe('table');
	const headerCells = table!.querySelectorAll('thead tr:last-child th');
	const rowCells = table!.querySelectorAll('tbody tr:first-child td');
	const centerX = (element: Element) => {
		const bounds = element.getBoundingClientRect();
		return bounds.left + bounds.width / 2;
	};
	expect(getComputedStyle(headerCells[0]!.querySelector('span')!).display).toBe('none');
	expect(getComputedStyle(headerCells[2]!.querySelector('span')!).display).toBe('none');
	expect(getComputedStyle(headerCells[3]!.querySelector('span')!).display).toBe('none');
	expect(getComputedStyle(rowCells[0]!.querySelector(':scope > div > span')!).display).toBe('none');
	expect(getComputedStyle(headerCells[2]!.firstElementChild!).justifyContent).toBe('center');
	expect(getComputedStyle(headerCells[3]!.firstElementChild!).justifyContent).toBe('center');
	expect(getComputedStyle(headerCells[6]!.firstElementChild!).justifyContent).toBe('center');
	expect(
		Math.abs(centerX(headerCells[0]!.querySelector('svg')!) - centerX(headerCells[0]!))
	).toBeLessThan(1);
	expect(
		Math.abs(centerX(rowCells[0]!.firstElementChild!.firstElementChild!) - centerX(rowCells[0]!))
	).toBeLessThan(1);
	expect(
		Math.abs(centerX(headerCells[2]!.querySelector('svg')!) - centerX(headerCells[2]!))
	).toBeLessThan(1);
	expect(getComputedStyle(rowCells[2]!).textAlign).toBe('center');
	expect(getComputedStyle(rowCells[3]!).textAlign).toBe('center');
	expect(getComputedStyle(rowCells[6]!.firstElementChild!).justifyContent).toBe('center');
	expect(table!.querySelector('thead')!.getBoundingClientRect().height).toBeLessThanOrEqual(50);
	expect(rowCells[1]!.querySelector('div')).toHaveTextContent('Student');
	expect(getComputedStyle(rowCells[1]!.querySelector('div')!).display).not.toBe('none');
	await expect
		.element(page.getByRole('link', { name: /A question title that needs room/ }))
		.toBeVisible();
	const actionsButton = page.getByRole('button', { name: 'Actions' });
	await actionsButton.click();
	await expect.element(page.getByRole('menuitem', { name: 'Open A+ profile' })).toBeVisible();
	await actionsButton.click();
	expect(document.documentElement.scrollWidth).toBe(document.documentElement.clientWidth);
});

test('clicking a staff row opens its question while action controls stay independent', async () => {
	await page.viewport(1280, 800);
	const staffCourse = { ...course, role: 'ASSISTANT' as const };
	await render(CodeQuestionListPage, {
		props: { course: staffCourse, list: list('Question') }
	});

	await page.getByRole('cell', { name: 'Student' }).click();
	expect(goto).toHaveBeenCalledWith('/programming/code-questions/Ab3dEf6hIj9K');

	vi.mocked(goto).mockClear();
	await page.getByRole('button', { name: 'Actions' }).click();
	await page.getByRole('menuitem', { name: 'Copy share link' }).click();
	expect(goto).not.toHaveBeenCalled();
});

test('staff can delete a question and focus returns to the list heading', async () => {
	await page.viewport(1280, 800);
	vi.mocked(deleteCodeQuestion).mockResolvedValue({ status: 'deleted' });
	const staffCourse = { ...course, role: 'ASSISTANT' as const };
	await render(CodeQuestionListPage, {
		props: { course: staffCourse, list: list('Question to delete') }
	});

	await page.getByRole('button', { name: 'Actions' }).click();
	await page.getByRole('menuitem', { name: 'Delete' }).click();
	await page.getByRole('button', { name: 'Delete permanently' }).click();

	await vi.waitFor(() =>
		expect(deleteCodeQuestion).toHaveBeenCalledWith({
			courseId: course.id,
			requestId: 'Ab3dEf6hIj9K',
			expectedUpdatedAtMillis: 1
		})
	);
	await expect.element(page.getByText('Question to delete')).not.toBeInTheDocument();
	const heading = page.getByRole('heading', { name: 'Code questions' });
	await vi.waitFor(() => expect(document.activeElement).toBe(heading.element()));
});

test('student deletion removes the card immediately', async () => {
	vi.mocked(deleteCodeQuestion).mockResolvedValue({ status: 'deleted' });
	await render(CodeQuestionListPage, {
		props: { course, list: list('Question to delete') }
	});

	await page.getByRole('button', { name: 'Delete' }).click();
	await page.getByRole('button', { name: 'Delete permanently' }).click();

	await expect.element(page.getByText('Question to delete')).not.toBeInTheDocument();
	await expect.element(page.getByText('No code questions')).toBeInTheDocument();
});

test('keeps a question visible when deletion detects a stale request', async () => {
	vi.mocked(deleteCodeQuestion).mockResolvedValue({
		status: 'conflict',
		reason: 'request'
	});
	await render(CodeQuestionListPage, {
		props: { course, list: list('Question from the old course') }
	});

	await page.getByRole('button', { name: 'Delete' }).click();
	await page.getByRole('button', { name: 'Delete permanently' }).click();

	await expect.element(page.getByText('Question from the old course')).toBeInTheDocument();
	await expect.element(page.getByRole('dialog')).toBeInTheDocument();
});
