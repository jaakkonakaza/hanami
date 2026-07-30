<script lang="ts">
	import { cn } from '$lib/utils/tailwind';

	let {
		visibility = 'desktop',
		class: className
	}: {
		visibility?: 'desktop' | 'mobile' | 'always';
		class?: string;
	} = $props();
</script>

<span
	class={cn(
		'px-1 text-surface-700 select-none',
		visibility === 'desktop' && 'hidden md:block',
		visibility === 'mobile' && 'md:hidden',
		className
	)}
	aria-hidden="true">/</span
>
