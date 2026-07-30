/**
 * Syntax data used only while rendering.
 * Assessments store raw source excerpts and derive this structure when rendering feedback.
 */
export type StaticCodeBlock = {
	lines: {
		line: number;
		tokens: {
			text: string;
			color: string | null;
			colorDark: string | null;
			colorGithubLight?: string | null;
			colorGithubDark?: string | null;
			colorCatppuccinLatte?: string | null;
			colorCatppuccinMocha?: string | null;
			highlighted: boolean;
		}[];
	}[];
};
