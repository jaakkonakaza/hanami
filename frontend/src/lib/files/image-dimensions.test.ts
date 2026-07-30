import { describe, expect, it } from 'vitest';
import { imageDimensions } from './image-dimensions';

const fromHex = (mime: string, hex: string) =>
	`data:${mime};base64,${btoa(
		(hex.match(/../g) ?? []).map((byte) => String.fromCharCode(Number.parseInt(byte, 16))).join('')
	)}`;

/** Real 37x19 encodings, so the parsers meet the segment layouts encoders actually emit. */
const PNG =
	'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAACUAAAATCAIAAACY31PkAAAAIklEQVR4nGP4z8BAT0RXy0btG7Vv1L5R+0btG7Vv1D66IADdaLxgBuFdbQAAAABJRU5ErkJggg==';
const GIF =
	'data:image/gif;base64,R0lGODdhJQATAJEAAAAAAP8AAP///wAAACH5BAQAAAAALAAAAAAlABMAAAIYjI+py+0Po5y02ouz3rz7D4biSJbmiaYFADs=';
/** Carries an EXIF block and a Photoshop segment before the frame header. */
const JPEG =
	'data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAASABIAAD/4QBMRXhpZgAATU0AKgAAAAgAAYdpAAQAAAABAAAAGgAAAAAAA6ABAAMAAAABAAEAAKACAAQAAAABAAAAJaADAAQAAAABAAAAEwAAAAD/7QA4UGhvdG9zaG9wIDMuMAA4QklNBAQAAAAAAAA4QklNBCUAAAAAABDUHYzZjwCyBOmACZjs+EJ+/8AAEQgAEwAlAwEiAAIRAQMRAf/EAB8AAAEFAQEBAQEBAAAAAAAAAAABAgMEBQYHCAkKC//EALUQAAIBAwMCBAMFBQQEAAABfQECAwAEEQUSITFBBhNRYQcicRQygZGhCCNCscEVUtHwJDNicoIJChYXGBkaJSYnKCkqNDU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6g4SFhoeIiYqSk5SVlpeYmZqio6Slpqeoqaqys7S1tre4ubrCw8TFxsfIycrS09TV1tfY2drh4uPk5ebn6Onq8fLz9PX29/j5+v/EAB8BAAMBAQEBAQEBAQEAAAAAAAABAgMEBQYHCAkKC//EALURAAIBAgQEAwQHBQQEAAECdwABAgMRBAUhMQYSQVEHYXETIjKBCBRCkaGxwQkjM1LwFWJy0QoWJDThJfEXGBkaJicoKSo1Njc4OTpDREVGR0hJSlNUVVZXWFlaY2RlZmdoaWpzdHV2d3h5eoKDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uLj5OXm5+jp6vLz9PX29/j5+v/bAEMAAgICAgICAwICAwUDAwMFBgUFBQUGCAYGBgYGCAoICAgICAgKCgoKCgoKCgwMDAwMDA4ODg4ODw8PDw8PDw8PD//bAEMBAgICBAQEBwQEBxALCQsQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEP/dAAQAA//aAAwDAQACEQMRAD8A+L6KKK/lM/38CiiigAooooA//9D4vooor+Uz/fwKKKKACiiigD//2Q==';

describe('imageDimensions', () => {
	it('reads a PNG header', () => {
		expect(imageDimensions(PNG)).toEqual({ width: 37, height: 19 });
	});

	it('reads a GIF header', () => {
		expect(imageDimensions(GIF)).toEqual({ width: 37, height: 19 });
	});

	it('scans past JPEG metadata segments to the frame header', () => {
		expect(imageDimensions(JPEG)).toEqual({ width: 37, height: 19 });
	});

	it('walks over JPEG markers that carry no length field', () => {
		// SOI, two fill bytes, TEM, RST0, then SOF0 with height 0x13 and width 0x25. None of the
		// three markers between SOI and the frame has a length, so a walker that assumes one reads
		// image bytes as a segment size and never finds the frame.
		const jpeg = fromHex(
			'image/jpeg',
			'ffd8ffffff01ffd0ffc00011080013002500000000000000000000000000'
		);

		expect(imageDimensions(jpeg)).toEqual({ width: 37, height: 19 });
	});

	it('reads both WebP frame layouts', () => {
		/** `RIFF`, a file size nothing reads here, then `WEBP`. */
		const riff = '524946460000000057454250';
		// `VP8 `, chunk size, frame tag, the 9d012a sync code, then width and height as 16-bit values.
		const lossy = fromHex('image/webp', `${riff}56503820000000000000009d012a25001300`);
		// Lossless packs 36 | (18 << 14), which is 0x048024, little-endian after the 0x2f signature.
		const lossless = fromHex('image/webp', `${riff}5650384c000000002f248004000000000000`);

		expect(imageDimensions(lossy)).toEqual({ width: 37, height: 19 });
		expect(imageDimensions(lossless)).toEqual({ width: 37, height: 19 });
	});

	it('gives nothing rather than a guess for input it cannot read', () => {
		expect(imageDimensions(null)).toBeNull();
		expect(imageDimensions('data:image/svg+xml;base64,PHN2Zy8+')).toBeNull();
		expect(imageDimensions('data:image/png,not-base64')).toBeNull();
		expect(imageDimensions(`data:image/png;base64,${btoa('short')}`)).toBeNull();
	});
});
