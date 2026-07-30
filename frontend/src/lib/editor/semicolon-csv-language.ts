import { StreamLanguage, type StringStream, type StreamParser } from '@codemirror/language';

type CsvParserState = {
	row: number;
	column: number;
};

function finishLine(stream: StringStream, state: CsvParserState, token: string): string {
	if (stream.eol()) state.row += 1;
	return token;
}

const semicolonCsvParser: StreamParser<CsvParserState> = {
	startState: () => ({ row: 0, column: 0 }),
	token(stream, state) {
		if (stream.sol()) state.column = 0;
		if (stream.peek() === ';') {
			stream.next();
			state.column += 1;
			return finishLine(stream, state, 'separator');
		}

		if (stream.peek() === '"') {
			stream.next();
			while (!stream.eol()) {
				if (stream.next() !== '"') continue;
				if (stream.peek() === '"') {
					stream.next();
					continue;
				}
				break;
			}
			return finishLine(stream, state, state.row === 0 ? 'propertyName' : 'string');
		}

		stream.eatWhile((character) => character !== ';');
		return finishLine(
			stream,
			state,
			state.row === 0 ? 'propertyName' : state.column === 0 ? 'string' : 'variableName'
		);
	},
	blankLine(state) {
		state.row += 1;
	}
};

export const semicolonCsvLanguage = StreamLanguage.define(semicolonCsvParser);
