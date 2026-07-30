import type { AnnotationTone, PhraseTone } from '$lib/annotations/models';

export const RUBRIC_TONES = ['good', 'note', 'improve'] as const satisfies readonly PhraseTone[];
export const ANNOTATION_TONES = [
	'good',
	'info',
	'note',
	'improve'
] as const satisfies readonly AnnotationTone[];

export function isAnnotationTone(value: unknown): value is AnnotationTone {
	return typeof value === 'string' && ANNOTATION_TONES.includes(value as AnnotationTone);
}

export const toneStyles: Record<
	AnnotationTone,
	{ dot: string; solidDot: string; border: string; text: string; bg: string }
> = {
	good: {
		dot: 'bg-success-100 text-success-950 dark:bg-success-950 dark:text-success-100',
		solidDot: 'bg-success-500 dark:bg-success-400',
		border: 'border-success-600/40 dark:border-success-500/40',
		text: 'text-success-900 dark:text-success-300',
		bg: 'bg-success-50 dark:bg-success-950/40'
	},
	info: {
		dot: 'bg-tertiary-100 text-tertiary-950 dark:bg-tertiary-950 dark:text-tertiary-100',
		solidDot: 'bg-tertiary-500 dark:bg-tertiary-400',
		border: 'border-tertiary-600/40 dark:border-tertiary-500/40',
		text: 'text-tertiary-950 dark:text-tertiary-300',
		bg: 'bg-tertiary-50 dark:bg-tertiary-950/40'
	},
	note: {
		dot: 'bg-warning-100 text-warning-950 dark:bg-warning-950 dark:text-warning-100',
		solidDot: 'bg-warning-500 dark:bg-warning-400',
		border: 'border-warning-500/40 dark:border-warning-400/40',
		text: 'text-warning-950 dark:text-warning-300',
		bg: 'bg-warning-50 dark:bg-warning-950/40'
	},
	improve: {
		dot: 'bg-error-100 text-error-950 dark:bg-error-800 dark:text-error-100',
		solidDot: 'bg-error-500 dark:bg-error-400',
		border: 'border-error-600/40 dark:border-error-500/40',
		text: 'text-error-800 dark:text-error-300',
		bg: 'bg-error-50 dark:bg-error-950/40'
	}
};

export const toneSymbols: Record<AnnotationTone, string> = {
	good: '+',
	info: 'i',
	note: '=',
	improve: '-'
};
