import {
	findNodeAtLocation,
	getNodeValue,
	parseTree,
	printParseErrorCode,
	type JSONPath,
	type Node,
	type ParseError
} from 'jsonc-parser';
import type { ConfigurationDiagnostic } from './configuration-editor';

export type ParsedJsonDocument =
	| { valid: true; root: Node; value: unknown }
	| { valid: false; diagnostics: ConfigurationDiagnostic[] };

function diagnosticRange(source: string, offset: number, length: number) {
	let from = Math.max(0, Math.min(offset, source.length));
	let to = Math.max(from, Math.min(offset + Math.max(length, 1), source.length));
	if (to === from && source.length > 0) {
		if (from === source.length) from -= 1;
		to = from + 1;
	}
	return { from, to };
}

function parseErrorMessage(error: ParseError): string {
	switch (printParseErrorCode(error.error)) {
		case 'PropertyNameExpected':
			return 'Expected a property name.';
		case 'ValueExpected':
			return 'Expected a JSON value.';
		case 'ColonExpected':
			return 'Expected a colon after the property name.';
		case 'CommaExpected':
			return 'Expected a comma between values.';
		case 'CloseBraceExpected':
			return 'Expected a closing brace.';
		case 'CloseBracketExpected':
			return 'Expected a closing bracket.';
		case 'EndOfFileExpected':
			return 'Unexpected content after the JSON document.';
		case 'InvalidCommentToken':
			return 'Comments are not allowed in JSON.';
		case 'UnexpectedEndOfString':
			return 'Unterminated string.';
		case 'InvalidEscapeCharacter':
			return 'Invalid escape sequence.';
		default:
			return 'Invalid JSON syntax.';
	}
}

export function parseJsonDocument(source: string): ParsedJsonDocument {
	const errors: ParseError[] = [];
	const root = parseTree(source, errors, {
		allowTrailingComma: false,
		disallowComments: true
	});
	if (!root || errors.length > 0) {
		return {
			valid: false,
			diagnostics: (errors.length > 0 ? errors : [{ error: 4, offset: 0, length: 0 }]).map(
				(error) => ({
					...diagnosticRange(source, error.offset, error.length),
					message: parseErrorMessage(error),
					severity: 'error'
				})
			)
		};
	}
	return { valid: true, root, value: getNodeValue(root) };
}

export function diagnosticAtJsonPath(
	source: string,
	root: Node,
	path: JSONPath,
	message: string
): ConfigurationDiagnostic {
	let node = findNodeAtLocation(root, path);
	if (!node && path.length > 0) node = findNodeAtLocation(root, path.slice(0, -1));
	return {
		...diagnosticRange(source, node?.offset ?? 0, node?.length ?? source.length),
		message,
		severity: 'error'
	};
}
