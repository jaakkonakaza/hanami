export type CsvRange = { from: number; to: number };

export type ParsedSemicolonCsv = {
	rows: string[][];
	cellRanges: CsvRange[][];
	rowRanges: CsvRange[];
};

export class SemicolonCsvParseError extends Error {
	constructor(
		message: string,
		readonly offset: number
	) {
		super(message);
	}
}

export function parseSemicolonCsvDocument(source: string): ParsedSemicolonCsv {
	const rows: string[][] = [];
	const cellRanges: CsvRange[][] = [];
	const rowRanges: CsvRange[] = [];
	let row: string[] = [];
	let ranges: CsvRange[] = [];
	let cell = '';
	let quoted = false;
	let closedQuote = false;
	let fieldStarted = false;
	let cellStart = 0;
	let rowStart = 0;

	function pushCell(end: number) {
		row.push(cell);
		ranges.push({ from: cellStart, to: Math.max(cellStart, end) });
	}

	function pushRow(end: number) {
		pushCell(end);
		if (row.some(Boolean)) {
			rows.push(row);
			cellRanges.push(ranges);
			rowRanges.push({ from: rowStart, to: Math.max(rowStart, end) });
		}
		row = [];
		ranges = [];
		cell = '';
		fieldStarted = false;
		closedQuote = false;
	}

	for (let index = 0; index < source.length; index += 1) {
		const character = source[index];
		if (quoted && character === '"' && source[index + 1] === '"') {
			cell += '"';
			index += 1;
		} else if (quoted && character === '"') {
			quoted = false;
			closedQuote = true;
		} else if (!fieldStarted && character === '"') {
			quoted = true;
			fieldStarted = true;
		} else if (closedQuote && character !== ';' && character !== '\n' && character !== '\r') {
			throw new SemicolonCsvParseError('Unexpected character after the closing quote.', index);
		} else if (!quoted && character === '"') {
			throw new SemicolonCsvParseError('Quote must begin a field', index);
		} else if (!quoted && character === ';') {
			pushCell(index);
			cell = '';
			fieldStarted = false;
			closedQuote = false;
			cellStart = index + 1;
		} else if (!quoted && (character === '\n' || character === '\r')) {
			pushRow(index);
			if (character === '\r' && source[index + 1] === '\n') index += 1;
			cellStart = index + 1;
			rowStart = index + 1;
		} else {
			cell += character;
			fieldStarted = true;
		}
	}
	if (quoted) {
		throw new SemicolonCsvParseError(
			'The quoted CSV field is missing a closing quote.',
			Math.max(cellStart, source.length - 1)
		);
	}
	pushRow(source.length);
	return { rows, cellRanges, rowRanges };
}

export function parseSemicolonCsv(source: string): string[][] {
	return parseSemicolonCsvDocument(source).rows;
}
