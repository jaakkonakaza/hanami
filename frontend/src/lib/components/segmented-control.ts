import { cn } from '$lib/utils/tailwind';

export const segmentedControlClass = cn(
	'relative gap-1 rounded-xl border-0 bg-surface-100-900 p-1',
	'[&:has(>[data-orientation=horizontal])]:items-center'
);

export const segmentedIndicatorClass = cn(
	'h-(--height) w-(--width) rounded-lg bg-surface-50-950 shadow-sm',
	'transition-[left,top,width,height]! duration-150! ease-out!',
	'motion-reduce:transition-none! motion-reduce:duration-0!'
);

export const segmentedItemClass = cn(
	'relative z-10 cursor-pointer justify-center rounded-lg font-medium text-surface-600-400',
	'transition-colors duration-150 hover:bg-surface-200-800 hover:text-surface-950-50',
	'hover:filter-none!',
	'data-[state=checked]:text-surface-950-50 data-[state=checked]:hover:bg-transparent',
	'in-[[data-part=control]:has(>[data-part=indicator][hidden])]:data-[state=checked]:bg-surface-50-950',
	'in-[[data-part=control]:has(>[data-part=indicator][hidden])]:data-[state=checked]:hover:bg-surface-50-950!',
	'in-[[data-part=control]:has(>[data-part=indicator][hidden])]:data-[state=checked]:shadow-sm',
	'data-[focus-visible]:outline-2 data-[focus-visible]:outline-offset-1 data-[focus-visible]:outline-focus-ring',
	'data-[disabled]:pointer-events-none data-[disabled]:cursor-default data-[disabled]:opacity-40 motion-reduce:transition-none'
);

export const segmentedItemTextClass = 'text-inherit';
