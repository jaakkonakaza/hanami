import { cn } from '$lib/utils/tailwind';

export const comboboxLabelClass = cn('mb-1 block text-sm font-medium text-surface-700-300');

export const comboboxControlClass = cn(
	'flex w-full items-center rounded-lg border border-surface-300-700 bg-surface-50-950',
	'focus-within:border-focus-ring focus-within:ring-1 focus-within:ring-focus-ring'
);

export const comboboxInputClass = cn(
	'min-w-0 grow border-0 bg-transparent p-0 text-sm! text-surface-950-50! shadow-none ring-0 outline-none',
	'placeholder:text-surface-600-400'
);

export const comboboxTriggerClass = cn('shrink-0 rounded p-1 text-surface-500 hover:preset-tonal');

export const comboboxPositionerClass = cn('z-60!');

export const comboboxContentClass = cn(
	'max-h-72 overflow-y-auto rounded-xl border border-surface-300-700 bg-surface-50-950 p-1 shadow-xl outline-none'
);

export const comboboxItemClass = cn(
	'cursor-pointer rounded-lg px-3 py-2 text-sm text-surface-700-300 outline-none',
	'data-[highlighted]:bg-surface-100-900',
	'data-[state=checked]:bg-surface-200-800! data-[state=checked]:font-semibold',
	'data-[state=checked]:text-surface-900-100!'
);
