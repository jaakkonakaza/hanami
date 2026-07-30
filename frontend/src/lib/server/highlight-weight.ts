import type { LineData } from '$lib/files/highlight-model';

const stringWeight = (value: string | undefined): number => (value?.length ?? 0) * 2;

export function lineDataWeight(data: LineData): number {
	let weight = 256;
	for (const style of data.palette) {
		weight +=
			64 +
			stringWeight(style.colorDark) +
			stringWeight(style.colorLight) +
			stringWeight(style.colorGithubDark) +
			stringWeight(style.colorGithubLight) +
			stringWeight(style.colorCatppuccinLatte) +
			stringWeight(style.colorCatppuccinMocha);
	}
	for (const line of data.lines) {
		weight += 96;
		for (const token of line.tokens) {
			weight += 48 + stringWeight(token.text);
		}
	}
	return weight;
}

export function optionalStringWeight(value: string | undefined): number {
	return stringWeight(value);
}
