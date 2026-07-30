<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import FilePreviewBody from './FilePreviewBody.svelte';

	const previewImage = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(`
		<svg xmlns="http://www.w3.org/2000/svg" width="640" height="280" viewBox="0 0 640 280">
			<rect width="640" height="280" rx="24" fill="#fadae8"/>
			<path d="M112 196 240 88l84 72 64-52 140 88" fill="none" stroke="#a8557f" stroke-width="18" stroke-linecap="round" stroke-linejoin="round"/>
			<circle cx="466" cy="82" r="34" fill="#315c8c"/>
		</svg>
	`)}`;

	const { Story } = defineMeta({
		title: 'Files/File preview body',
		component: FilePreviewBody,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Shared media dispatch for feedback and grading file cards. It selects image, download, or caller-supplied code content while each domain card retains its own header, actions, annotations, and error behavior.'
				}
			}
		}
	});
</script>

<Story name="Kinds" asChild>
	<div
		class="grid w-[44rem] max-w-[92vw] divide-y divide-surface-300-700 overflow-hidden rounded-xl border border-surface-300-700 bg-surface-50-950"
	>
		<FilePreviewBody
			kind="image"
			filename="diagram.svg"
			image={{
				dataUrl: previewImage,
				aplusUrl: 'https://plus.cs.aalto.fi/submissions/42/files/diagram.svg'
			}}
		>
			<p>Code fallback</p>
		</FilePreviewBody>
		<FilePreviewBody
			kind="download"
			filename="large-results.csv"
			download={{
				aplusUrl: 'https://plus.cs.aalto.fi/submissions/42/files/large-results.csv',
				source: 'file'
			}}
		>
			<p>Code fallback</p>
		</FilePreviewBody>
		<FilePreviewBody kind="code" filename="main.ts">
			<pre class="overflow-x-auto overflow-y-hidden p-4 text-sm"><code
					>export const answer = 42;</code
				></pre>
		</FilePreviewBody>
	</div>
</Story>

<Story name="Image available only in A+" asChild>
	<div
		class="w-[34rem] max-w-[92vw] overflow-hidden rounded-xl border border-surface-300-700 bg-surface-50-950"
	>
		<FilePreviewBody
			kind="image"
			filename="full-resolution-diagram.png"
			image={{
				dataUrl: null,
				aplusUrl: 'https://plus.cs.aalto.fi/submissions/42/files/full-resolution-diagram.png'
			}}
		>
			<p>Code fallback</p>
		</FilePreviewBody>
	</div>
</Story>
