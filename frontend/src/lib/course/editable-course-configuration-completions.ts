import type { JsonCompletionSchema } from '$lib/editor/json-completion';
import type { VersionedCourseConfiguration } from './course-configuration-models';
import type { EditableCourseConfiguration } from './editable-course-configuration';

const stringValue = { type: 'string' } as const;
const nullableString = { type: 'nullable', value: stringValue } as const;

export function editableCourseConfigurationCompletionSchema(
	settings: VersionedCourseConfiguration,
	highlightLanguageIds: readonly string[]
): Extract<JsonCompletionSchema, { type: 'object' }> {
	const languageValues = [...new Set(['en', 'fi', 'sv', ...settings.languages])];
	const properties = {
		name: stringValue,
		languages: {
			type: 'array',
			items: { type: 'string', values: languageValues }
		},
		highlightLanguages: {
			type: 'array',
			items: { type: 'string', values: highlightLanguageIds }
		},
		courseConfigUrl: nullableString,
		templates: {
			type: 'object',
			properties: {
				automaticExtensions: { type: 'boolean' },
				extensions: { type: 'array', items: stringValue },
				excludedPathSegments: { type: 'array', items: stringValue }
			}
		},
		visibleTagSlugs: {
			type: 'array',
			items: { type: 'string', values: settings.tags.map((tag) => tag.slug) }
		},
		listed: { type: 'boolean' }
	} as const satisfies Record<keyof EditableCourseConfiguration, JsonCompletionSchema>;
	return {
		type: 'object',
		properties
	};
}
