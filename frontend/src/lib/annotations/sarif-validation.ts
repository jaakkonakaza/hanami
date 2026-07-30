import { Validator, type OutputUnit, type Schema } from '@cfworker/json-schema';
import * as v from 'valibot';
import { parseFileKey, type FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from '$lib/review/review-files';
import sarifSchema from '$lib/annotations/sarif-schema-2.1.0.json';
import {
	sarifLogSchema,
	uriToFileId,
	type HanamiSarifLog,
	type SarifRegion
} from '$lib/annotations/sarif';

export type SarifValidationIssue = {
	path: string;
	message: string;
};

const validator = new Validator(sarifSchema as Schema, '4', true);

function appendPath(path: string, segment: string): string {
	if (/^\d+$/.test(segment)) return `${path}[${segment}]`;
	if (/^[A-Za-z_$][\w$]*$/.test(segment)) return `${path}.${segment}`;
	return `${path}[${JSON.stringify(segment)}]`;
}

function propertyFromError(error: OutputUnit): string | null {
	const match = /(?:Property|property) ("(?:\\.|[^"])*")/.exec(error.error);
	if (!match) return null;
	try {
		return JSON.parse(match[1]);
	} catch {
		return null;
	}
}

export function validateHanamiSarif(
	value: unknown,
	expectedAutomationId: string
): { valid: true; log: HanamiSarifLog } | { valid: false; issue: SarifValidationIssue } {
	const officialIssue = validateOfficialSarif(value);
	if (officialIssue) return { valid: false, issue: officialIssue };

	const result = v.safeParse(sarifLogSchema, value);
	if (!result.success) {
		const issue = result.issues[0];
		let path = '$';
		for (const segment of issue.path ?? []) path = appendPath(path, String(segment.key));
		return { valid: false, issue: { path, message: issue.message } };
	}

	if (result.output.runs[0].automationDetails.id !== expectedAutomationId) {
		return {
			valid: false,
			issue: {
				path: '$.runs[0].automationDetails.id',
				message: `must equal ${JSON.stringify(expectedAutomationId)}`
			}
		};
	}

	return { valid: true, log: result.output };
}

function issuePath(error: OutputUnit): string {
	let path = '$';
	for (const segment of error.instanceLocation
		.replace(/^#/, '')
		.split('/')
		.slice(1)
		.map((part) => part.replaceAll('~1', '/').replaceAll('~0', '~'))) {
		path = appendPath(path, segment);
	}
	const property = propertyFromError(error);
	if (property) path = appendPath(path, property);
	return path;
}

export function validateOfficialSarif(value: unknown): SarifValidationIssue | null {
	const result = validator.validate(value);
	if (result.valid) return null;
	const error =
		result.errors.findLast(
			(candidate) =>
				candidate.keyword === 'additionalProperties' || candidate.keyword === 'required'
		) ?? result.errors.at(-1);
	if (!error) return { path: '$', message: 'does not satisfy the SARIF 2.1.0 schema' };
	return {
		path: issuePath(error),
		message:
			error.keyword === 'additionalProperties'
				? 'is not a recognized SARIF property'
				: error.keyword === 'required'
					? 'is required'
					: error.error.replace(/\.$/, '')
	};
}

type SarifSourceFile = Pick<LoadedFile, 'code'>;

function lineText(file: SarifSourceFile, line: number): string | null {
	const tokens = file.code.lines[line - 1]?.tokens;
	return tokens ? tokens.map((token) => token.text).join('') : null;
}

function selectedText(file: SarifSourceFile, region: SarifRegion): string | null {
	const endLine = region.endLine ?? region.startLine;
	const selected: string[] = [];
	for (let line = region.startLine; line <= endLine; line += 1) {
		const text = lineText(file, line);
		if (text === null) return null;
		selected.push(text);
	}

	const startColumn = region.startColumn ?? 1;
	const endColumn = region.endColumn ?? selected[selected.length - 1].length + 1;
	if (
		startColumn > selected[0].length + 1 ||
		endColumn > selected[selected.length - 1].length + 1
	) {
		return null;
	}
	if (selected.length === 1 && endColumn < startColumn) return null;
	selected[0] = selected[0].slice(startColumn - 1);
	selected[selected.length - 1] = selected[selected.length - 1].slice(
		0,
		endColumn - (selected.length === 1 ? startColumn : 1)
	);
	return selected.join('\n');
}

function validateRegion(
	file: SarifSourceFile,
	region: SarifRegion,
	path: string
): SarifValidationIssue | null {
	const endLine = region.endLine ?? region.startLine;
	const startText = lineText(file, region.startLine);
	if (startText === null) {
		return { path: `${path}.startLine`, message: 'is outside the file' };
	}
	const endText = lineText(file, endLine);
	if (endText === null) {
		return { path: `${path}.endLine`, message: 'is outside the file' };
	}
	const startColumn = region.startColumn ?? 1;
	if (startColumn > startText.length + 1) {
		return { path: `${path}.startColumn`, message: 'is outside the line' };
	}
	if (region.endColumn !== undefined) {
		if (region.endColumn > endText.length + 1) {
			return { path: `${path}.endColumn`, message: 'is outside the line' };
		}
		if (endLine === region.startLine && region.endColumn < startColumn) {
			return { path: `${path}.endColumn`, message: 'must not precede startColumn' };
		}
	}
	const snippet = region.snippet?.text;
	if (snippet !== undefined && selectedText(file, region) !== snippet) {
		return { path: `${path}.snippet.text`, message: 'does not match the referenced source' };
	}
	return null;
}

function comparePosition(
	left: { line: number; column: number },
	right: { line: number; column: number }
): number {
	return left.line - right.line || left.column - right.column;
}

function contextProperlyContainsRegion(
	file: SarifSourceFile,
	region: SarifRegion,
	context: SarifRegion
): boolean {
	const regionEndLine = region.endLine ?? region.startLine;
	const contextEndLine = context.endLine ?? context.startLine;
	const regionEndText = lineText(file, regionEndLine);
	const contextEndText = lineText(file, contextEndLine);
	if (regionEndText === null || contextEndText === null) return false;

	const regionStart = { line: region.startLine, column: region.startColumn ?? 1 };
	const contextStart = { line: context.startLine, column: context.startColumn ?? 1 };
	const regionEnd = {
		line: regionEndLine,
		column: region.endColumn ?? regionEndText.length + 1
	};
	const contextEnd = {
		line: contextEndLine,
		column: context.endColumn ?? contextEndText.length + 1
	};
	return (
		comparePosition(contextStart, regionStart) <= 0 &&
		comparePosition(contextEnd, regionEnd) >= 0 &&
		(comparePosition(contextStart, regionStart) < 0 || comparePosition(contextEnd, regionEnd) > 0)
	);
}

export async function validateSarifFiles(
	log: HanamiSarifLog,
	loadFile: (ref: FileRef) => Promise<SarifSourceFile | null>
): Promise<SarifValidationIssue | null> {
	const files = new Map<string, Promise<SarifSourceFile | null>>();
	for (const [runIndex, run] of log.runs.entries()) {
		for (const [resultIndex, result] of run.results.entries()) {
			const location = result.locations?.[0]?.physicalLocation;
			if (!location?.region) continue;
			const path = `$.runs[${runIndex}].results[${resultIndex}].locations[0].physicalLocation`;
			const fileId = uriToFileId(location.artifactLocation.uri);
			let ref: FileRef;
			try {
				ref = parseFileKey(fileId);
			} catch {
				return { path: `${path}.artifactLocation.uri`, message: 'does not identify a Hanami file' };
			}
			let pending = files.get(fileId);
			if (!pending) {
				pending = loadFile(ref);
				files.set(fileId, pending);
			}
			let file: SarifSourceFile | null;
			try {
				file = await pending;
			} catch {
				return { path: `${path}.artifactLocation.uri`, message: 'could not be loaded' };
			}
			if (!file) {
				return { path: `${path}.artifactLocation.uri`, message: 'does not exist' };
			}

			const regionIssue = validateRegion(file, location.region, `${path}.region`);
			if (regionIssue) return regionIssue;
			if (location.contextRegion) {
				const contextIssue = validateRegion(file, location.contextRegion, `${path}.contextRegion`);
				if (contextIssue) return contextIssue;
				if (!contextProperlyContainsRegion(file, location.region, location.contextRegion)) {
					return {
						path: `${path}.contextRegion`,
						message: 'must properly contain region'
					};
				}
			}
		}
	}
	return null;
}
