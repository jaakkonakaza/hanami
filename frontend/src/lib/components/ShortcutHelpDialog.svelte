<script lang="ts" module>
	import type { Shortcut } from '$lib/utils/keyboard-shortcuts';

	export type ShortcutItem = { alternatives: Shortcut[]; label: string };
	export type Group = { title: string; shortcuts: ShortcutItem[] };
</script>

<script lang="ts">
	import AppDialog from '$lib/components/AppDialog.svelte';
	import Kbd from '$lib/components/Kbd.svelte';
	import KeyboardIcon from '@lucide/svelte/icons/keyboard';
	import { m } from '$lib/paraglide/messages';

	let { title, groups, onclose }: { title: string; groups: Group[]; onclose: () => void } =
		$props();
</script>

<AppDialog {title} {onclose} showClose bodyClass="p-4">
	{#snippet icon()}
		<KeyboardIcon class="size-5 text-surface-700-300" aria-hidden="true" />
	{/snippet}
	<div class="mt-2 flex flex-col gap-4">
		{#each groups as group (group.title)}
			<section>
				<h3 class="mb-1.5 text-xs font-medium text-surface-600-400">
					{group.title}
				</h3>
				<ul class="flex flex-col">
					{#each group.shortcuts as shortcut (shortcut.label)}
						<li
							class="flex items-center justify-between gap-4 rounded-md px-1 py-1.5 text-sm text-surface-800-200"
						>
							<span>{shortcut.label}</span>
							<span class="flex shrink-0 items-center gap-1">
								{#if shortcut.alternatives.length === 0}
									<span
										class="rounded border border-surface-300-700 px-1.5 py-0.5 text-xs text-surface-600-400"
									>
										{m.composer_help_mouse()}
									</span>
								{:else}
									{#each shortcut.alternatives as chord, index (index)}
										{#if index > 0}
											<span class="text-xs text-surface-500">/</span>
										{/if}
										<Kbd
											shortcut={chord}
											class="bg-surface-100-800 rounded border border-surface-300-700 px-1.5 py-0.5"
										/>
									{/each}
								{/if}
							</span>
						</li>
					{/each}
				</ul>
			</section>
		{/each}
	</div>
</AppDialog>
