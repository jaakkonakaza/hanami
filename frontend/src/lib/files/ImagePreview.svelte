<script lang="ts">
	import { m } from '$lib/paraglide/messages';
	import { imageDimensions } from './image-dimensions';

	let {
		dataUrl,
		aplusUrl,
		alt
	}: { dataUrl: string | null; aplusUrl: string | undefined; alt: string } = $props();

	/** Lets the box be reserved before the browser decodes the image, so the card does not resize. */
	const size = $derived(imageDimensions(dataUrl));
</script>

{#if dataUrl}
	<div
		class="flex justify-center rounded-b-lg p-4 [background:repeating-conic-gradient(rgba(0,0,0,0.05)_0%_25%,transparent_0%_50%)_0_0/16px_16px] dark:[background:repeating-conic-gradient(rgba(255,255,255,0.05)_0%_25%,transparent_0%_50%)_0_0/16px_16px]"
	>
		<img
			src={dataUrl}
			{alt}
			width={size?.width}
			height={size?.height}
			class="max-h-[40rem] max-w-full object-contain"
		/>
	</div>
{:else}
	<div class="flex flex-col items-center gap-1 rounded-b-lg p-8 text-sm text-surface-600-400">
		<p>{m.review_image_too_large()}</p>
		<a
			href={aplusUrl}
			target="_blank"
			rel="noopener noreferrer"
			class="text-primary-950 underline hover:no-underline dark:text-primary-300"
		>
			{m.review_image_open_in_aplus()}
		</a>
	</div>
{/if}
