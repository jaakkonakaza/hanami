import * as v from 'valibot';

export const GENERATED_ID_LENGTH = 12;
export const GENERATED_ID_PATTERN = /^[0-9A-Za-z]{12}$/;
export const generatedIdSchema = v.pipe(v.string(), v.regex(GENERATED_ID_PATTERN));

const ALPHABET = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz';
const UNBIASED_BYTE_LIMIT = Math.floor(256 / ALPHABET.length) * ALPHABET.length;

export function isGeneratedId(value: unknown): value is string {
	return typeof value === 'string' && GENERATED_ID_PATTERN.test(value);
}

export function generatedId(): string {
	let id = '';
	const bytes = new Uint8Array(GENERATED_ID_LENGTH);
	while (id.length < GENERATED_ID_LENGTH) {
		crypto.getRandomValues(bytes);
		for (const byte of bytes) {
			if (byte >= UNBIASED_BYTE_LIMIT) continue;
			id += ALPHABET[byte % ALPHABET.length];
			if (id.length === GENERATED_ID_LENGTH) break;
		}
	}
	return id;
}

/** Maps a stable seed onto the same fixed-width alphabet as random Hanami IDs. */
export function deterministicGeneratedId(seed: string): string {
	let hash = 0x6c62272e07bb014262b821756295c58dn;
	for (const character of seed) {
		hash ^= BigInt(character.codePointAt(0) ?? 0);
		hash = BigInt.asUintN(128, hash * 0x1000000000000000000013bn);
	}
	let id = '';
	const radix = BigInt(ALPHABET.length);
	for (let index = 0; index < GENERATED_ID_LENGTH; index++) {
		id += ALPHABET[Number(hash % radix)];
		hash /= radix;
	}
	return id;
}
