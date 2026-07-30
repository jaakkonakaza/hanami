import type { JsonCompletionSchema } from '$lib/editor/json-completion';

const stringValue = { type: 'string' } as const;
const numberValue = { type: 'number' } as const;
const nullableNumber = { type: 'nullable', value: numberValue } as const;

export function rubricCompletionSchema(languages: readonly string[]): JsonCompletionSchema {
	const localizedText: JsonCompletionSchema = {
		type: 'object',
		properties: Object.fromEntries(languages.map((language) => [language, stringValue]))
	};
	const level: JsonCompletionSchema = {
		type: 'object',
		properties: {
			id: stringValue,
			columnId: stringValue,
			descriptor: localizedText
		}
	};
	const phrase: JsonCompletionSchema = {
		type: 'object',
		properties: {
			id: stringValue,
			points: nullableNumber,
			text: localizedText,
			tone: { type: 'string', values: ['good', 'note', 'improve'] },
			group: { type: 'nullable', value: localizedText }
		}
	};
	const category: JsonCompletionSchema = {
		type: 'object',
		properties: {
			id: stringValue,
			title: localizedText,
			maxPoints: numberValue,
			gradeScale: {
				type: 'nullable',
				value: {
					type: 'object',
					properties: {
						max: numberValue,
						step: numberValue
					}
				}
			},
			levels: { type: 'array', items: level },
			phrases: { type: 'array', items: phrase }
		}
	};
	const column: JsonCompletionSchema = {
		type: 'object',
		properties: {
			id: stringValue,
			title: localizedText,
			fraction: numberValue
		}
	};

	return {
		type: 'object',
		properties: {
			title: stringValue,
			type: { type: 'string', values: ['matrix', 'points', 'scale'] },
			aggregation: { type: 'string', values: ['sum', 'average'] },
			categories: { type: 'array', items: category },
			outputMaxPoints: nullableNumber,
			columns: { type: 'array', items: column }
		}
	};
}
