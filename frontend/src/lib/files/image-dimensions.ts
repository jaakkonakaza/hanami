export type ImageDimensions = { width: number; height: number };

/** Enough of a JPEG to reach the frame header past any colour profile or thumbnail. */
const JPEG_SCAN_LIMIT = 65_536;

function bytesFromDataUrl(dataUrl: string, limit: number): Uint8Array | null {
	const comma = dataUrl.indexOf(',');
	if (comma === -1 || !dataUrl.slice(0, comma).includes(';base64')) return null;
	// Base64 encodes three bytes per four characters, and the slice must land on a group boundary.
	const encoded = dataUrl.slice(comma + 1, comma + 1 + Math.ceil(limit / 3) * 4);
	try {
		const binary = atob(encoded);
		return Uint8Array.from(binary, (character) => character.charCodeAt(0));
	} catch {
		return null;
	}
}

const startsWith = (bytes: Uint8Array, signature: number[], at = 0): boolean =>
	signature.every((byte, index) => bytes[at + index] === byte);

const u16 = (bytes: Uint8Array, at: number): number => (bytes[at] << 8) | bytes[at + 1];
const u16le = (bytes: Uint8Array, at: number): number => bytes[at] | (bytes[at + 1] << 8);
const u32 = (bytes: Uint8Array, at: number): number =>
	((bytes[at] << 24) | (bytes[at + 1] << 16) | (bytes[at + 2] << 8) | bytes[at + 3]) >>> 0;

function pngSize(bytes: Uint8Array): ImageDimensions | null {
	if (!startsWith(bytes, [0x89, 0x50, 0x4e, 0x47])) return null;
	return { width: u32(bytes, 16), height: u32(bytes, 20) };
}

function gifSize(bytes: Uint8Array): ImageDimensions | null {
	if (!startsWith(bytes, [0x47, 0x49, 0x46, 0x38])) return null;
	return { width: u16le(bytes, 6), height: u16le(bytes, 8) };
}

/**
 * The dimensions live in the frame header, which sits behind a variable run of other segments. Fill
 * bytes and the standalone markers carry no length field, so they step by themselves; reading a
 * length there would take image bytes for a segment size and walk off into the entropy data.
 */
function jpegSize(bytes: Uint8Array): ImageDimensions | null {
	if (!startsWith(bytes, [0xff, 0xd8])) return null;
	let at = 2;
	while (at + 9 < bytes.length) {
		if (bytes[at] !== 0xff) return null;
		const marker = bytes[at + 1];
		if (marker === 0xff) {
			at += 1;
			continue;
		}
		if (marker === 0x01 || (marker >= 0xd0 && marker <= 0xd9)) {
			at += 2;
			continue;
		}
		const isFrame = marker >= 0xc0 && marker <= 0xcf && ![0xc4, 0xc8, 0xcc].includes(marker);
		if (isFrame) return { width: u16(bytes, at + 7), height: u16(bytes, at + 5) };
		at += 2 + u16(bytes, at + 2);
	}
	return null;
}

function webpSize(bytes: Uint8Array): ImageDimensions | null {
	if (
		!startsWith(bytes, [0x52, 0x49, 0x46, 0x46]) ||
		!startsWith(bytes, [0x57, 0x45, 0x42, 0x50], 8)
	)
		return null;
	if (startsWith(bytes, [0x56, 0x50, 0x38, 0x58], 12)) {
		const width = 1 + (bytes[24] | (bytes[25] << 8) | (bytes[26] << 16));
		return { width, height: 1 + (bytes[27] | (bytes[28] << 8) | (bytes[29] << 16)) };
	}
	if (startsWith(bytes, [0x56, 0x50, 0x38, 0x20], 12)) {
		return { width: u16le(bytes, 26) & 0x3fff, height: u16le(bytes, 28) & 0x3fff };
	}
	if (startsWith(bytes, [0x56, 0x50, 0x38, 0x4c], 12)) {
		// Lossless packs both dimensions, less one, into 28 bits after the signature byte.
		const packed = bytes[21] | (bytes[22] << 8) | (bytes[23] << 16) | (bytes[24] << 24);
		return { width: 1 + (packed & 0x3fff), height: 1 + ((packed >>> 14) & 0x3fff) };
	}
	return null;
}

/**
 * Intrinsic size read from an image's own header, so an `img` can reserve its box before the browser
 * decodes it. Returns null for a format that is not covered, which leaves the element unsized rather
 * than wrongly sized.
 */
export function imageDimensions(dataUrl: string | null): ImageDimensions | null {
	if (!dataUrl) return null;
	const bytes = bytesFromDataUrl(dataUrl, JPEG_SCAN_LIMIT);
	if (!bytes || bytes.length < 30) return null;
	const size = pngSize(bytes) ?? gifSize(bytes) ?? webpSize(bytes) ?? jpegSize(bytes);
	if (!size || !Number.isFinite(size.width) || !Number.isFinite(size.height)) return null;
	return size.width > 0 && size.height > 0 ? size : null;
}
