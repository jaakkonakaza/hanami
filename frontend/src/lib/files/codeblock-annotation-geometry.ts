import {
	annotationId,
	endColumn,
	endLine,
	startColumn,
	startLine,
	tone,
	type Annotation
} from '$lib/annotations/annotations';
import type { LineData } from './highlight-model';
import type { CodeLine } from './codeblock-model';

export type AnnotationRenderData = {
	id: string;
	original: Annotation;
	startLine: number;
	endLine: number;
	tone: ReturnType<typeof tone>;
	startColumn: number;
	endColumn: number;
};

export type InlineCommentLayout = {
	offsetsById: Record<string, number>;
	heightsByLine: Record<number, number>;
};

export function annotationRenderData(
	annotations: Annotation[],
	source: LineData,
	lines: CodeLine[]
): AnnotationRenderData[] {
	return annotations.map((annotation) => {
		const firstLine = Math.min(Math.max(1, startLine(annotation)), lines.length);
		const lastLine = Math.min(Math.max(firstLine, endLine(annotation)), lines.length);
		return {
			id: annotationId(annotation),
			original: annotation,
			startLine: firstLine,
			endLine: lastLine,
			tone: tone(annotation),
			startColumn: startColumn(annotation),
			endColumn: endColumn(annotation, source)
		};
	});
}

export function inlineCommentLayout(
	annotations: AnnotationRenderData[],
	editorHeights: Record<string, number>
): InlineCommentLayout {
	const offsetsById: Record<string, number> = {};
	const heightsByLine: Record<number, number> = {};
	for (const annotation of annotations) {
		offsetsById[annotation.id] = heightsByLine[annotation.endLine] ?? 0;
		heightsByLine[annotation.endLine] =
			(heightsByLine[annotation.endLine] ?? 0) + (editorHeights[annotation.id] ?? 0);
	}
	return { offsetsById, heightsByLine };
}
