import * as v from 'valibot';

const URL_SAFE_BASE64_PATTERN = /^[0-9A-Za-z_-]+$/;
const POSITIVE_INTEGER_PATTERN = /^[1-9]\d*$/;
const MAX_SAFE_INTEGER = BigInt(Number.MAX_SAFE_INTEGER);
const MAX_SAFE_INTEGER_DIGITS = String(Number.MAX_SAFE_INTEGER).length;

export function boundedPageItems<const TItemSchema extends v.GenericSchema>(
	itemSchema: TItemSchema,
	maxItems: number
) {
	return v.pipe(v.array(itemSchema), v.maxLength(maxItems));
}

export function nullablePageCursor<const TCursorSchema extends v.GenericSchema>(
	cursorSchema: TCursorSchema
) {
	return v.nullable(cursorSchema);
}

export function boundedPageSchema<
	const TItemSchema extends v.GenericSchema,
	const TCursorSchema extends v.GenericSchema
>(itemSchema: TItemSchema, maxItems: number, cursorSchema: TCursorSchema) {
	return v.object({
		items: boundedPageItems(itemSchema, maxItems),
		nextCursor: nullablePageCursor(cursorSchema)
	});
}

export function urlSafeBase64CursorSchema(maxChars: number) {
	return v.pipe(
		v.string(),
		v.minLength(1),
		v.maxLength(maxChars),
		v.regex(URL_SAFE_BASE64_PATTERN),
		v.check((cursor) => cursor.length % 4 !== 1, 'Cursor must be unpadded URL-safe Base64')
	);
}

export const positiveSafeIntegerCursorSchema = v.pipe(
	v.string(),
	v.maxLength(MAX_SAFE_INTEGER_DIGITS),
	v.check(
		(value) => POSITIVE_INTEGER_PATTERN.test(value) && BigInt(value) <= MAX_SAFE_INTEGER,
		'Cursor must be a positive safe integer'
	)
);
