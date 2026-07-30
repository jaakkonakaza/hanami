import { describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import type { Course } from '$lib/course/model/course';
import type { CodeQuestionDetail, LoadedCodeQuestionFile } from './model';
import CodeQuestionWorkspaceTestHarness from './CodeQuestionWorkspaceTestHarness.svelte';

vi.mock(import('$app/navigation'), () => ({
	beforeNavigate: vi.fn(),
	goto: vi.fn()
}));

const id = 'Ab3dEf6hIj9K';
const course = {
	id: 1,
	slug: 'programming',
	name: 'Programming',
	languages: ['en'],
	highlightLanguages: ['kotlin'],
	role: 'STUDENT',
	available: true
} satisfies Course;
const detail = {
	summary: {
		id,
		studentUserId: 12,
		studentUsername: 'student',
		studentName: 'Student',
		participantPageUrl: 'http://plus:8000/participants/12',
		title: 'Server-rendered question',
		fileCount: 1,
		questionCount: 1,
		contentBytes: 23,
		createdAtMillis: 1,
		updatedAtMillis: 1,
		expiresAtMillis: 7 * 86_400_000 + 1
	},
	files: [{ id, path: 'build.gradle.kts', byteSize: 23, lineCount: 1 }],
	questions: [
		{
			id: 'Question0001',
			fileId: id,
			region: { startLine: 1, startColumn: 1, endLine: 1, endColumn: 8 },
			markdown: 'Why is this plugin needed?'
		}
	],
	editable: false
} satisfies CodeQuestionDetail;
const initialFile = {
	id,
	path: 'build.gradle.kts',
	lines: {
		paletteId: 'test',
		palette: [],
		lines: [
			{
				line: 1,
				isTemplate: false,
				tokens: [{ text: 'plugins { kotlin("jvm") }', style: 0 }]
			}
		]
	}
} satisfies LoadedCodeQuestionFile;

describe('CodeQuestionWorkspace SSR', () => {
	it('renders the initial code and its question without a loading placeholder', () => {
		const { body } = render(CodeQuestionWorkspaceTestHarness, {
			props: { course, detail, initialFile, aplusUrl: 'https://plus.example' }
		});

		expect(body).toContain('plugins { kotlin("jvm") }');
		expect(body).toContain('Why is this plugin needed?');
		expect(body).toContain('build.gradle.kts');
		expect(body).not.toContain('aria-busy="true"');
		expect(body).not.toContain('skeleton-bar');
		expect(body).toContain('href="https://plus.example/participants/12"');
	});

	it('renders a file placeholder without loading the file during SSR', () => {
		const loadFile = vi.fn(async () => initialFile);
		const { body } = render(CodeQuestionWorkspaceTestHarness, {
			props: {
				course,
				detail,
				initialFile: null,
				services: {
					loadFile,
					update: vi.fn(),
					deleteFile: vi.fn(),
					delete: vi.fn()
				}
			}
		});

		expect(loadFile).not.toHaveBeenCalled();
		expect(body).toContain('aria-busy="true"');
		expect(body).toContain('skeleton-bar');
	});
});
