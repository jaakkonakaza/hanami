import { describe, expect, it } from 'vitest';
import { configuration } from './course-configuration-test-fixtures';
import { editableCourseConfigurationCompletionSchema } from './editable-course-configuration-completions';
import { EDITABLE_COURSE_CONFIGURATION_KEYS } from './editable-course-configuration';

describe('editable course configuration completions', () => {
	it('covers the complete editable contract and reads current tag choices', () => {
		const settings = configuration({
			tags: [{ slug: 'current-tag', name: 'Current', description: '', color: '', fontWhite: false }]
		});
		const schema = editableCourseConfigurationCompletionSchema(settings, ['python']);

		expect(Object.keys(schema.properties)).toEqual(EDITABLE_COURSE_CONFIGURATION_KEYS);
		expect(schema.properties.visibleTagSlugs).toMatchObject({
			items: { values: ['current-tag'] }
		});
	});
});
