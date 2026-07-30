import { describe, expect, it } from 'vitest';
import { fileKey } from '$lib/submissions/model/file-ref';
import { buildGradingFileTree, orderGradingFileViews } from './grading-file-order';

const key = (filename: string) =>
	fileKey({
		weekId: 1,
		module: 'capstone',
		filename,
		exerciseId: 25,
		submissionId: 517
	});

describe('grading file order', () => {
	it('uses the tree order for document file views', () => {
		const filenames = [
			'README.md',
			'assets/students.txt',
			'docs/architecture.md',
			'pyproject.toml',
			'src/incident/report.py',
			'tests/test_report.py'
		];
		const views = filenames.map((filename) => ({ key: key(filename), filename }));

		expect(orderGradingFileViews(views).map((view) => view.filename)).toEqual([
			'assets/students.txt',
			'docs/architecture.md',
			'src/incident/report.py',
			'tests/test_report.py',
			'pyproject.toml',
			'README.md'
		]);
		expect(buildGradingFileTree(views.map((view) => view.key)).map((item) => item.title)).toEqual([
			'assets',
			'docs',
			'src',
			'tests',
			'pyproject.toml',
			'README.md'
		]);
	});
});
