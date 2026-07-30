import type { AnnotationTone } from '$lib/annotations/models';

export const annotationToneColors: Record<
	AnnotationTone,
	{ heading: string; headingDark: string; highlight: string; highlightDark: string }
> = {
	good: {
		heading: '#15803d',
		headingDark: '#86efac',
		highlight: '#dcfce7',
		highlightDark: '#14532d'
	},
	info: {
		heading: '#0f766e',
		headingDark: '#5eead4',
		highlight: '#ccfbf1',
		highlightDark: '#134e4a'
	},
	note: {
		heading: '#854d0e',
		headingDark: '#fde047',
		highlight: '#fef9c3',
		highlightDark: '#4b460d'
	},
	improve: {
		heading: '#b91c1c',
		headingDark: '#fca5a5',
		highlight: '#fee2e2',
		highlightDark: '#7f1d1d'
	}
};
