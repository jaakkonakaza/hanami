<script lang="ts">
	import BookOpenIcon from '@lucide/svelte/icons/book-open';
	import ScaleIcon from '@lucide/svelte/icons/scale';
	import ShieldIcon from '@lucide/svelte/icons/shield';
	import { resolve } from '$app/paths';
	import { m } from '$lib/paraglide/messages';

	let {
		site
	}: {
		site: { github: string | null; docs: string | null; license: string; version: string };
	} = $props();
</script>

<footer class="mt-12 flex w-full flex-col gap-2 px-6 pb-4">
	<div
		class="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs text-surface-700 dark:text-surface-400"
	>
		{#if site.docs}
			<a
				href={site.docs}
				target="_blank"
				rel="noopener noreferrer"
				class="inline-flex items-center gap-1.5 hover:text-surface-900-100 hover:underline"
			>
				<BookOpenIcon class="size-3.5" />
				{m.footer_docs()}
			</a>
		{/if}
		{#if site.github}
			<a
				href={site.github}
				target="_blank"
				rel="noopener noreferrer"
				class="inline-flex items-center gap-1.5 hover:text-surface-900-100 hover:underline"
			>
				<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" class="size-3.5">
					<path
						d="M12 0C5.37 0 0 5.37 0 12c0 5.31 3.435 9.795 8.205 11.385.6.105.825-.255.825-.57 0-.285-.015-1.23-.015-2.235-3.015.555-3.795-.735-4.035-1.41-.135-.345-.72-1.41-1.23-1.695-.42-.225-1.02-.78-.015-.795.945-.015 1.62.87 1.845 1.23 1.08 1.815 2.805 1.305 3.495.99.105-.78.42-1.305.765-1.605-2.67-.3-5.46-1.335-5.46-5.925 0-1.305.465-2.385 1.23-3.225-.12-.3-.54-1.53.12-3.18 0 0 1.005-.315 3.3 1.23.96-.27 1.98-.405 3-.405s2.04.135 3 .405c2.295-1.56 3.3-1.23 3.3-1.23.66 1.65.24 2.88.12 3.18.765.84 1.23 1.905 1.23 3.225 0 4.605-2.805 5.625-5.475 5.925.435.375.81 1.095.81 2.22 0 1.605-.015 2.895-.015 3.3 0 .315.225.69.825.57A12.02 12.02 0 0 0 24 12c0-6.63-5.37-12-12-12z"
					/>
				</svg>
				GitHub
			</a>
		{/if}
		<a
			href={site.license}
			target="_blank"
			rel="noopener noreferrer"
			class="inline-flex items-center gap-1.5 hover:text-surface-900-100 hover:underline"
		>
			<ScaleIcon class="size-3.5" />
			{m.footer_license()}
		</a>
		<a
			href={resolve('/privacy')}
			class="inline-flex items-center gap-1.5 hover:text-surface-900-100 hover:underline"
		>
			<ShieldIcon class="size-3.5" />
			{m.footer_privacy()}
		</a>
		<span class="ml-auto font-display">v{site.version}</span>
	</div>
</footer>
