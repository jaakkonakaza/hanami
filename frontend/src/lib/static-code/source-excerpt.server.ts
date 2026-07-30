import {
	sourceExcerptContainsRegion,
	type SourceExcerpt,
	type SourceRegion
} from '$lib/annotations/annotations';
import type { LineData } from '$lib/files/highlight-model';
import { highlightToLines } from '$lib/server/highlighter';
import { staticCodeForExcerpt } from '$lib/static-code/build';
import type { StaticCodeBlock } from '$lib/static-code/model';

function plainLines(text: string): LineData {
	return {
		paletteId: 'plain',
		palette: [],
		lines: text.split('\n').map((line, index) => ({
			line: index + 1,
			isTemplate: false,
			tokens: [{ text: line, style: -1 }]
		}))
	};
}

/**
 * Rendering derives syntax data on demand. If a grammar cannot load, feedback uses the exact raw
 * source and selection range in an uncoloured block.
 */
export async function renderSourceExcerpt(
	excerpt: SourceExcerpt,
	region: SourceRegion
): Promise<StaticCodeBlock | null> {
	if (!sourceExcerptContainsRegion(excerpt, region)) return null;
	let highlighted: LineData;
	try {
		highlighted = await highlightToLines({
			code: excerpt.text,
			lang: excerpt.sourceLanguage ?? 'text'
		});
	} catch {
		highlighted = plainLines(excerpt.text);
	}
	return staticCodeForExcerpt(highlighted, excerpt, region);
}
