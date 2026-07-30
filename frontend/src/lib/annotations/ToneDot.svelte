<script lang="ts">
	import type { AnnotationTone } from '$lib/annotations/models';
	import { toneStyles, toneSymbols } from '$lib/annotations/tone';
	import { cn } from '$lib/utils/tailwind';

	let {
		tone,
		symbol = true,
		class: className
	}: { tone: AnnotationTone | null; symbol?: boolean; class?: string } = $props();

	const style = $derived(toneStyles[tone ?? 'note']);
</script>

<span
	class={cn(
		'flex size-4 shrink-0 items-center justify-center rounded-full text-[11px] leading-none font-bold',
		symbol ? style.dot : style.solidDot,
		className
	)}
	aria-hidden="true">{symbol ? toneSymbols[tone ?? 'note'] : ''}</span
>
