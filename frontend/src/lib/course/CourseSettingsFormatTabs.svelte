<script lang="ts">
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';

	let {
		active,
		csvDisabled = false,
		onJson,
		onCsv
	}: {
		active: 'json' | 'csv';
		csvDisabled?: boolean;
		onJson: () => void;
		onCsv: () => void;
	} = $props();

	function tabClass(selected: boolean): string {
		return cn(
			'flex items-center border-b-2 px-4 text-sm font-medium transition-colors',
			selected
				? 'border-primary-500 bg-surface-100-900 text-surface-950-50'
				: 'border-transparent text-surface-600-400 hover:bg-surface-100-900 hover:text-surface-950-50'
		);
	}
</script>

<div class="flex self-stretch" role="group" aria-label={m.settings_code_editor()}>
	<button
		type="button"
		aria-pressed={active === 'json'}
		class={tabClass(active === 'json')}
		onclick={onJson}
	>
		{m.settings_transfer_json()}
	</button>
	<button
		type="button"
		aria-pressed={active === 'csv'}
		disabled={csvDisabled}
		class={tabClass(active === 'csv')}
		onclick={onCsv}
	>
		{m.settings_transfer_csv()}
	</button>
</div>
