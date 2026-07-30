/** Source-location metadata used only while materializing the synthetic test course. */
export type WholeLineRegion = {
	startLine: number;
	endLine?: number;
	startColumn?: number;
	endColumn?: number;
};

export type SourceAnchor = {
	before: string;
	after?: string;
};

function normalizedLines(source: string): string[] {
	return source.replaceAll('\r\n', '\n').replaceAll('\r', '\n').split('\n');
}

function occurrences(lines: readonly string[], selection: readonly string[]): number[] {
	const found: number[] = [];
	for (let index = 0; index + selection.length <= lines.length; index += 1) {
		if (selection.every((line, offset) => lines[index + offset] === line)) found.push(index);
	}
	return found;
}

function isSemanticAnchor(text: string): boolean {
	return /^\s*(?:(?:async\s+)?def|class|object|trait|enum|interface|record|(?:final\s+)?case\s+class)\b/.test(
		text
	);
}

function uniqueStableDeclaration(
	templateLines: readonly string[],
	submittedLines: readonly string[],
	from: number,
	direction: -1 | 1
): { templateIndex: number; submittedIndex: number; text: string } | null {
	for (let index = from; index >= 0 && index < templateLines.length; index += direction) {
		const text = templateLines[index];
		if (
			isSemanticAnchor(text) &&
			templateLines.filter((line) => line === text).length === 1 &&
			submittedLines.filter((line) => line === text).length === 1
		) {
			return {
				templateIndex: index,
				submittedIndex: submittedLines.indexOf(text),
				text
			};
		}
	}
	return null;
}

/**
 * Moves a whole-line fixture region after source variants insert lines.
 * Repeated selections use nearby unique declarations to identify the intended occurrence.
 */
export function relocateWholeLineRegion(
	templateSource: string,
	submittedSource: string,
	region: WholeLineRegion
): { region: { startLine: number; endLine?: number }; anchor: SourceAnchor } {
	if (region.startColumn !== undefined || region.endColumn !== undefined) {
		throw new Error('Test-course SARIF anchors must select complete source lines');
	}
	const templateLines = normalizedLines(templateSource);
	const submittedLines = normalizedLines(submittedSource);
	const endLine = region.endLine ?? region.startLine;
	const selection = templateLines.slice(region.startLine - 1, endLine);
	if (selection.length !== endLine - region.startLine + 1) {
		throw new Error('Test-course SARIF anchor is outside its template source');
	}

	const candidates = occurrences(submittedLines, selection);
	if (candidates.length === 0) {
		throw new Error('Test-course SARIF anchor does not exist in the submitted source');
	}
	const before = uniqueStableDeclaration(templateLines, submittedLines, region.startLine - 1, -1);
	if (!before) throw new Error('Test-course SARIF anchor has no stable preceding context');
	const after = uniqueStableDeclaration(templateLines, submittedLines, endLine, 1);
	const bounded = candidates.filter(
		(candidate) =>
			candidate >= before.submittedIndex &&
			(after === null || candidate + selection.length - 1 < after.submittedIndex)
	);
	if (bounded.length !== 1) {
		throw new Error('Test-course SARIF anchor remains ambiguous in the submitted source');
	}

	const startLine = bounded[0] + 1;
	return {
		region: {
			startLine,
			...(region.endLine !== undefined ? { endLine: startLine + selection.length - 1 } : {})
		},
		anchor: {
			before: before.text,
			...(after ? { after: after.text } : {})
		}
	};
}
