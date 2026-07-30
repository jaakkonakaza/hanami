const MINIMUM_CONTRAST = 4.5;

type Rgb = readonly [number, number, number];

function channel(value: number): number {
	const fraction = value / 255;
	return fraction <= 0.03928 ? fraction / 12.92 : ((fraction + 0.055) / 1.055) ** 2.4;
}

function relativeLuminance([red, green, blue]: Rgb): number {
	return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue);
}

function contrastOf(first: number, second: number): number {
	const [lighter, darker] = first > second ? [first, second] : [second, first];
	return (lighter + 0.05) / (darker + 0.05);
}

function rgb(color: string): Rgb | null {
	const hex = color.replace('#', '');
	const full =
		hex.length === 3 || hex.length === 4
			? hex
					.slice(0, 3)
					.split('')
					.map((digit) => digit + digit)
					.join('')
			: hex.slice(0, 6);
	if (full.length !== 6 || !/^[\da-f]{6}$/i.test(full)) return null;
	return [0, 2, 4].map((at) => Number.parseInt(full.slice(at, at + 2), 16)) as [
		number,
		number,
		number
	];
}

function contrastRatio(first: Rgb, second: Rgb): number {
	return contrastOf(relativeLuminance(first), relativeLuminance(second));
}

function mix(from: Rgb, to: Rgb, amount: number): Rgb {
	return from.map((value, index) => Math.round(value + (to[index] - value) * amount)) as [
		number,
		number,
		number
	];
}

function hex([red, green, blue]: Rgb): string {
	return `#${[red, green, blue].map((value) => value.toString(16).padStart(2, '0')).join('')}`;
}

/**
 * The colour to paint `foreground` in once `background` sits behind it. A syntax theme picks its
 * colours against the editor background, not against an annotation highlight, so its dimmest tokens
 * can vanish. Adjusting the original colour toward black or white retains its syntax hue; the neutral
 * fallback is reserved for an unparseable or otherwise unreachable colour.
 */
export function readableOn(foreground: string, background: string, fallback: string): string {
	const foregroundRgb = rgb(foreground);
	const backgroundRgb = rgb(background);
	if (foregroundRgb === null || backgroundRgb === null) return foreground;
	if (contrastRatio(foregroundRgb, backgroundRgb) >= MINIMUM_CONTRAST) return foreground;

	const target: Rgb = relativeLuminance(backgroundRgb) > 0.179 ? [0, 0, 0] : [255, 255, 255];
	if (contrastRatio(target, backgroundRgb) < MINIMUM_CONTRAST) return fallback;

	let low = 0;
	let high = 1;
	for (let attempt = 0; attempt < 12; attempt += 1) {
		const midpoint = (low + high) / 2;
		if (contrastRatio(mix(foregroundRgb, target, midpoint), backgroundRgb) >= MINIMUM_CONTRAST) {
			high = midpoint;
		} else {
			low = midpoint;
		}
	}
	return hex(mix(foregroundRgb, target, high));
}
