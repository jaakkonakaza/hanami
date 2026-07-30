<script lang="ts">
	import { untrack } from 'svelte';
	import { m } from '$lib/paraglide/messages';
	import CodeEditor from './CodeEditor.svelte';
	import CodeLanguageCombobox from './CodeLanguageCombobox.svelte';

	let {
		initialCode,
		initialLanguage,
		languages
	}: { initialCode: string; initialLanguage: string; languages: string[] } = $props();

	let code = $state(untrack(() => initialCode));
	let language = $state(untrack(() => initialLanguage));
</script>

<div
	class="w-[52rem] max-w-[94vw] overflow-hidden rounded-xl border border-surface-300-700 bg-surface-50-950"
>
	<div class="flex items-center justify-between gap-3 border-b border-surface-300-700 p-2">
		<span class="truncate font-mono text-xs text-surface-600-400">{language}</span>
		<CodeLanguageCombobox
			{languages}
			defaultCodeLanguage={language}
			setCodeLanguage={(value) => (language = value)}
			class="w-52"
		/>
	</div>
	<div class="h-80 overflow-auto">
		<CodeEditor
			{code}
			{language}
			label={m.editor_code_block()}
			onCodeChange={(value) => (code = value)}
		/>
	</div>
</div>
