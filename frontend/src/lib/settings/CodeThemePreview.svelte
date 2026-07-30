<script lang="ts">
	import type { DarkCodeTheme, LightCodeTheme } from '$lib/stores/theme.svelte';

	let { theme, label }: { theme: LightCodeTheme | DarkCodeTheme; label: string } = $props();
</script>

<figure class="overflow-hidden rounded-lg border border-surface-300-700">
	<figcaption class="sr-only">{label}</figcaption>
	<pre
		data-code-theme={theme}
		aria-hidden="true"
		class="m-0 overflow-hidden bg-(--syntax-background) p-3 font-mono text-[0.7rem] leading-5 text-(--syntax-foreground)"><code
			><span class="hljs-keyword">const</span> <span class="hljs-title">greeting</span> = <span
				class="hljs-string">'Hanami'</span
			>;
<span class="hljs-comment">// Review with context</span>
<span class="hljs-keyword">return</span> <span class="hljs-title">greeting</span> + <span
				class="hljs-variable">student</span
			>.name;</code
		></pre>
</figure>
