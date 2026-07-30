export type HighlightStyle = {
	colorDark: string | undefined;
	colorLight: string | undefined;
	colorGithubDark: string | undefined;
	colorGithubLight: string | undefined;
	colorCatppuccinLatte: string | undefined;
	colorCatppuccinMocha: string | undefined;
};

export type HighlightLine = {
	line: number;
	isTemplate: boolean;
	tokens: {
		text: string;
		style: number;
	}[];
};

export type LineData = {
	paletteId: string;
	palette: HighlightStyle[];
	lines: HighlightLine[];
};

export function emptyLineData(): LineData {
	return { paletteId: '0', palette: [], lines: [] };
}
