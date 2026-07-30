import { afterEach, expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import { tick } from 'svelte';
import {
	annotationId,
	categoryId,
	contentHtml,
	endLine,
	newAnnotation,
	regionOf,
	startLine
} from '$lib/annotations/annotations';
import CodeBlock from './CodeBlock.svelte';
import { annotationState } from './codeblock-test-state.svelte';
import type { LineData } from '$lib/files/highlight-model';
import CodeBlockPreferenceHarness from './CodeBlockPreferenceHarness.svelte';
import {
	selectTextWithPointer,
	waitForActiveElementWithin
} from '../../test-utils/browser-interactions';

const SOURCE = ['def greet(name):', '    message = "Hello " + name', '    return message'];
const FILE_KEY = '1/mod/file.py@1:2';

const codeLines = (lines: string[]): LineData => ({
	paletteId: 'test',
	palette: [
		{
			colorLight: '#1f2328',
			colorDark: '#e6edf3',
			colorGithubLight: undefined,
			colorGithubDark: undefined,
			colorCatppuccinLatte: undefined,
			colorCatppuccinMocha: undefined
		}
	],
	lines: lines.map((text, index) => ({
		line: index + 1,
		isTemplate: false,
		tokens: [{ text, style: 0 }]
	}))
});

const editors = () => document.querySelectorAll('[id^="annotation-editor-"]');
const waitForEditorCount = (count: number) =>
	vi.waitFor(() => expect(editors()).toHaveLength(count), { timeout: 5_000 });

function controlledEmptyAnnotationGc() {
	const pending = new Set<() => void>();
	return {
		schedule(task: () => void) {
			pending.add(task);
			return () => pending.delete(task);
		},
		async flush() {
			while (pending.size > 0) {
				const tasks = [...pending];
				pending.clear();
				for (const task of tasks) task();
				await tick();
			}
		}
	};
}

const waitPastAnnotationCreation = async () => {
	await tick();
	await tick();
};

const confirmButton = () => page.getByRole('button', { name: 'Add annotation', exact: true });

const dispatchCodeKeydown = (init: KeyboardEventInit) => {
	document
		.querySelector<HTMLElement>('.code-wrapper')!
		.dispatchEvent(new KeyboardEvent('keydown', { ...init, bubbles: true }));
};

const selectWholeLine = async (line: number) => {
	const content = document.querySelector<HTMLElement>(
		`.code-line[data-line="${line}"] .code-content`
	)!;
	const range = document.createRange();
	range.selectNodeContents(content);
	const selection = window.getSelection()!;
	selection.removeAllRanges();
	selection.addRange(range);
	document
		.querySelector<HTMLElement>('pre.code-block')!
		.dispatchEvent(new KeyboardEvent('keyup', { key: 'Shift', bubbles: true }));
	await tick();
};

const addWholeLineAnnotation = async (line: number) => {
	await selectWholeLine(line);
	await confirmButton().click();
};

const realMatchMedia = window.matchMedia.bind(window);
afterEach(() => {
	window.matchMedia = realMatchMedia;
});

const stubCoarsePointer = () => {
	window.matchMedia = (query: string): MediaQueryList => {
		if (query !== '(pointer: coarse)') return realMatchMedia(query);
		return new Proxy(realMatchMedia(query), {
			get(target, property) {
				if (property === 'matches') return true;
				const value = Reflect.get(target, property, target);
				return typeof value === 'function' ? value.bind(target) : value;
			}
		});
	};
};

export {
	SOURCE,
	FILE_KEY,
	CodeBlock,
	CodeBlockPreferenceHarness,
	addWholeLineAnnotation,
	annotationId,
	annotationState,
	categoryId,
	codeLines,
	confirmButton,
	contentHtml,
	controlledEmptyAnnotationGc,
	dispatchCodeKeydown,
	editors,
	endLine,
	expect,
	newAnnotation,
	page,
	regionOf,
	render,
	selectWholeLine,
	selectTextWithPointer,
	startLine,
	stubCoarsePointer,
	test,
	userEvent,
	vi,
	waitForActiveElementWithin,
	waitForEditorCount,
	waitPastAnnotationCreation
};
