import { COURSE_SETTINGS_CSV_HEADER } from './course-configuration-models';
import { parseSemicolonCsvDocument } from './semicolon-csv';

export function graderEmailsFromCsv(source: string, userIds: number[]): Record<number, string> {
	let rows: string[][];
	try {
		rows = parseSemicolonCsvDocument(source).rows;
	} catch {
		return {};
	}
	const graderRows = rows.slice(1);
	if (
		rows[0]?.join(';') !== COURSE_SETTINGS_CSV_HEADER ||
		graderRows.length !== userIds.length ||
		graderRows.some((row) => row.length !== 4 || !row[0].trim())
	) {
		return {};
	}
	return Object.fromEntries(
		userIds
			.toSorted((left, right) => left - right)
			.map((userId, index) => [userId, graderRows[index][0].trim()])
	);
}
