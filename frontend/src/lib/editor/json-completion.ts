import type {
	Completion,
	CompletionContext,
	CompletionResult,
	CompletionSource
} from '@codemirror/autocomplete';
import { getLocation, type JSONPath } from 'jsonc-parser';

export type JsonCompletionSchema =
	| {
			type: 'object';
			properties: Readonly<Record<string, JsonCompletionSchema>>;
	  }
	| {
			type: 'array';
			items: JsonCompletionSchema;
	  }
	| {
			type: 'string';
			values?: readonly string[];
	  }
	| {
			type: 'number';
			values?: readonly number[];
	  }
	| {
			type: 'boolean';
	  }
	| {
			type: 'null';
	  }
	| {
			type: 'nullable';
			value: JsonCompletionSchema;
	  };

function schemaAtPath(schema: JsonCompletionSchema, path: JSONPath): JsonCompletionSchema | null {
	let current: JsonCompletionSchema | null = schema;
	for (const segment of path) {
		while (current?.type === 'nullable') current = current.value;
		if (typeof segment === 'number') {
			current = current?.type === 'array' ? current.items : null;
		} else {
			current = current?.type === 'object' ? (current.properties[segment] ?? null) : null;
		}
		if (!current) return null;
	}
	return current;
}

function initialValue(schema: JsonCompletionSchema): string {
	switch (schema.type) {
		case 'object':
			return '{}';
		case 'array':
			return '[]';
		case 'string':
			return JSON.stringify(schema.values?.[0] ?? '');
		case 'number':
			return String(schema.values?.[0] ?? 0);
		case 'boolean':
			return 'false';
		case 'null':
		case 'nullable':
			return 'null';
	}
}

function propertyCompletions(
	context: CompletionContext,
	schema: Extract<JsonCompletionSchema, { type: 'object' }>
): CompletionResult | null {
	const token = context.matchBefore(/"?[\w-]*/);
	if (!context.explicit && (!token || token.from === token.to)) return null;
	const options: Completion[] = Object.entries(schema.properties).map(([key, value]) => ({
		label: key,
		displayLabel: key,
		type: 'property',
		apply: `${JSON.stringify(key)}: ${initialValue(value)}`
	}));
	return {
		from: token?.from ?? context.pos,
		options,
		validFor: /^"?[\w-]*$/
	};
}

function valueOptions(schema: JsonCompletionSchema): Completion[] {
	switch (schema.type) {
		case 'nullable':
			return [
				{ label: 'null', type: 'keyword' },
				...valueOptions(schema.value).filter((option) => option.label !== 'null')
			];
		case 'string':
			return (schema.values ?? []).map((value) => ({
				label: JSON.stringify(value),
				displayLabel: value,
				type: 'text'
			}));
		case 'number':
			return (schema.values ?? []).map((value) => ({
				label: String(value),
				type: 'constant'
			}));
		case 'boolean':
			return [
				{ label: 'true', type: 'keyword' },
				{ label: 'false', type: 'keyword' }
			];
		case 'null':
			return [{ label: 'null', type: 'keyword' }];
		case 'object':
			return [{ label: '{}', type: 'class' }];
		case 'array':
			return [{ label: '[]', type: 'class' }];
	}
}

function valueCompletions(
	context: CompletionContext,
	schema: JsonCompletionSchema
): CompletionResult | null {
	const options = valueOptions(schema);
	if (options.length === 0) return null;
	const token = context.matchBefore(/(?:"[^"]*|[\w.-]*)/);
	if (!context.explicit && (!token || token.from === token.to)) return null;
	return {
		from: token?.from ?? context.pos,
		options,
		validFor: /^(?:"[^"]*|[\w.-]*)$/
	};
}

export function jsonCompletionSource(schema: JsonCompletionSchema): CompletionSource {
	return (context) => {
		const source = context.state.doc.toString();
		const location = getLocation(source, context.pos);
		if (location.isAtPropertyKey) {
			const parent = schemaAtPath(schema, location.path.slice(0, -1));
			return parent?.type === 'object' ? propertyCompletions(context, parent) : null;
		}
		const valueSchema = schemaAtPath(schema, location.path);
		return valueSchema ? valueCompletions(context, valueSchema) : null;
	};
}
