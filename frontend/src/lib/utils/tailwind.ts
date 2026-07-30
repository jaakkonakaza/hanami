import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';

export function cn(...inputs: ClassValue[]): string {
	return twMerge(clsx(inputs));
}

export const btnPrimary = 'btn preset-filled-primary-500';

export const navbarSecondaryButton =
	'touch-target inline-flex h-10 shrink-0 items-center justify-center gap-2 rounded-lg px-2.5 text-sm font-medium text-surface-900 transition-colors hover:bg-primary-100 disabled:pointer-events-none disabled:opacity-40';

export const navbarPrimaryButton =
	'touch-target inline-flex h-10 shrink-0 items-center justify-center gap-2 rounded-lg bg-primary-500 px-2.5 text-sm font-medium text-primary-contrast-500 transition-colors hover:bg-primary-500/90 disabled:pointer-events-none disabled:opacity-40';

export const navbarIconButton =
	'touch-target inline-flex size-10 shrink-0 items-center justify-center rounded-lg text-surface-900 transition-colors hover:bg-primary-100 disabled:pointer-events-none disabled:opacity-40';

export const navbarCrumbControl =
	'flex min-w-0 items-center gap-1.5 rounded px-1.5 py-1 text-sm text-surface-900 transition-colors hover:bg-primary-100 focus-visible:ring-2 focus-visible:ring-focus-ring focus-visible:outline-none disabled:pointer-events-none disabled:opacity-40';

export const tooltipPill =
	'flex w-fit cursor-default items-center justify-center rounded-full px-2 py-0.5 font-mono text-xs font-bold outline-none focus-visible:ring-2 focus-visible:ring-focus-ring';
