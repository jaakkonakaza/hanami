<script lang="ts">
	import ConfigurationEditorPanel from './ConfigurationEditorPanel.svelte';
	import { JSON_CONFIGURATION_FORMAT, type ConfigurationValidation } from './configuration-editor';

	let { saveOnly = false }: { saveOnly?: boolean } = $props();

	type Configuration = { name: string };

	let mounted = $state(true);
	let generatedSource = $state('{"name":"Initial"}');
	let savedSource = $state('{"name":"Initial"}');
	let source = $state<string | null>(null);
	let baseline = $state<string | null>(null);
	let conflicted = $state(false);
	let observedModelFingerprint = $state<string | null>(null);

	function validate(value: string): ConfigurationValidation<Configuration> {
		try {
			const parsed = JSON.parse(value) as Partial<Configuration>;
			return typeof parsed.name === 'string'
				? { valid: true, value: { name: parsed.name } }
				: { valid: false, error: 'Enter a name.' };
		} catch {
			return { valid: false, error: 'Invalid JSON.' };
		}
	}
</script>

<div class="flex h-[28rem] flex-col">
	<div class="flex gap-2">
		<button type="button" onclick={() => (mounted = !mounted)}>
			{mounted ? 'Unmount editor' : 'Remount editor'}
		</button>
		<button type="button" onclick={() => (generatedSource = '{"name":"Form edit"}')}>
			Change form
		</button>
		<button type="button" onclick={() => (savedSource = generatedSource)}>Mark saved</button>
	</div>
	{#if mounted}
		<div class="min-h-0 flex-1">
			<ConfigurationEditorPanel
				title="Configuration"
				{generatedSource}
				modelFingerprint={generatedSource}
				{savedSource}
				bind:source
				bind:baseline
				bind:conflicted
				bind:observedModelFingerprint
				format={JSON_CONFIGURATION_FORMAT}
				filename="configuration.json"
				messages={{
					valid: 'Configuration is valid',
					validating: 'Checking',
					unsaved: 'Unsaved changes',
					download: 'Download',
					save: 'Save',
					saveFailed: 'Save failed',
					syncConflict: 'Form and code changed',
					reloadFromModel: 'Use form version',
					applyToModel: 'Use code version'
				}}
				{validate}
				fingerprintValue={(value) => JSON.stringify(value)}
				onvalidchange={saveOnly ? undefined : (value) => (generatedSource = JSON.stringify(value))}
				onsave={saveOnly ? async () => null : undefined}
				onclose={() => undefined}
				detectModelConflicts={saveOnly}
				editorCanShrink
			/>
		</div>
	{/if}
</div>
