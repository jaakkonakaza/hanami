<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ImagePreview from './ImagePreview.svelte';

	const previewImage = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(`
		<svg xmlns="http://www.w3.org/2000/svg" width="640" height="300" viewBox="0 0 640 300">
			<rect width="640" height="300" rx="24" fill="#fadae8"/>
			<rect x="64" y="68" width="180" height="164" rx="16" fill="#a8557f"/>
			<rect x="396" y="68" width="180" height="164" rx="16" fill="#315c8c"/>
			<path d="M260 150h120" stroke="#4c4f69" stroke-width="12" stroke-linecap="round"/>
			<path d="m356 126 24 24-24 24" fill="none" stroke="#4c4f69" stroke-width="12" stroke-linecap="round" stroke-linejoin="round"/>
			<text x="154" y="158" text-anchor="middle" font-family="sans-serif" font-size="24" fill="white">Review</text>
			<text x="486" y="158" text-anchor="middle" font-family="sans-serif" font-size="24" fill="white">Feedback</text>
		</svg>
	`)}`;

	const { Story } = defineMeta({
		title: 'Files/Image preview',
		component: ImagePreview,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Loaded" asChild>
	<div class="w-[44rem] max-w-[92vw] overflow-hidden rounded-xl border border-surface-300-700">
		<ImagePreview dataUrl={previewImage} aplusUrl={undefined} alt="Review to feedback workflow" />
	</div>
</Story>

<Story name="Too large" asChild>
	<div
		class="w-[32rem] max-w-[90vw] overflow-hidden rounded-xl border border-surface-300-700 bg-surface-50-950"
	>
		<ImagePreview
			dataUrl={null}
			aplusUrl="https://plus.cs.aalto.fi/submissions/42/image"
			alt="Large submission diagram"
		/>
	</div>
</Story>
