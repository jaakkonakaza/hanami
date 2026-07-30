<script lang="ts">
	import Kbd from './Kbd.svelte';
	import type { Shortcut } from '$lib/utils/keyboard-shortcuts';
	import { setShortcutPlatform } from '$lib/utils/shortcut-platform.svelte';

	let { shortcut, isMac }: { shortcut: Shortcut; isMac: boolean } = $props();
	setShortcutPlatform(() => isMac);
</script>

<Kbd {shortcut} />
