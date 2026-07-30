import { describe, expect, it } from 'vitest';
import { COURSE_SETTINGS_CSV_HEADER } from './course-configuration-models';
import { parseSemicolonCsv } from './semicolon-csv';

describe('semicolon CSV', () => {
	it('parses quoted CSV fields with embedded delimiters and newlines', () => {
		const csv = `${COURSE_SETTINGS_CSV_HEADER}\n"quoted;user@example.com";fi;"group-a\nandy";reviewers\n`;
		expect(parseSemicolonCsv(csv)).toEqual([
			['email', 'languages', 'feedbackTags', 'gradingTags'],
			['quoted;user@example.com', 'fi', 'group-a\nandy', 'reviewers']
		]);
		expect(() =>
			parseSemicolonCsv('email;languages;feedbackTags;gradingTags\na"b;fi;andy;\n')
		).toThrow('Quote must begin a field');
	});
});
