import {
	CodeBlock,
	FILE_KEY,
	SOURCE,
	codeLines,
	expect,
	newAnnotation,
	render,
	test
} from './code-block-browser-test-support';
import { ANNOTATION_TONES } from '$lib/annotations/tone';
import type { AnnotationTone } from '$lib/annotations/models';

/** The ramp `toneStyles` gives each tone, which the comment card and the tone dot paint from. */
const RAMP: Record<AnnotationTone, string> = {
	good: '--color-success-500',
	info: '--color-tertiary-500',
	note: '--color-warning-500',
	improve: '--color-error-500'
};

const ANNOTATION_ID: Record<AnnotationTone, string> = {
	good: 'ToneGood0000',
	info: 'ToneInfo0000',
	note: 'ToneNote0000',
	improve: 'ToneImprove0'
};

/** Resolves a colour the way the browser will, so the comparison is not string matching. */
function resolved(color: string): string {
	const probe = document.createElement('span');
	probe.style.cssText = `position:absolute;visibility:hidden;background-color:${color}`;
	document.body.append(probe);
	const value = getComputedStyle(probe).backgroundColor;
	probe.remove();
	return value;
}

test('every annotation tone paints its highlight from that tone ramp', async () => {
	await render(CodeBlock, {
		props: {
			lines: codeLines(SOURCE),
			fileKey: FILE_KEY,
			annotations: ANNOTATION_TONES.map((tone, index) =>
				newAnnotation(
					{ startLine: 1, startColumn: 1 + index * 4, endLine: 1, endColumn: 4 + index * 4 },
					{ id: ANNOTATION_ID[tone], tone, contentHtml: '<p>note</p>' }
				)
			),
			externalAnnotationIds: new Set(ANNOTATION_TONES.map((tone) => ANNOTATION_ID[tone]))
		}
	});

	for (const tone of ANNOTATION_TONES) {
		const piece = document.querySelector<HTMLElement>(`#a-${ANNOTATION_ID[tone]} .hitarea`)!;
		expect(getComputedStyle(piece).backgroundColor).toBe(
			resolved(`color-mix(in srgb, var(${RAMP[tone]}) 28%, transparent)`)
		);
	}
});
