<script lang="ts">
	import ShortcutHelpDialog, { type Group } from '$lib/components/ShortcutHelpDialog.svelte';
	import { shortcuts as appShortcuts } from '$lib/utils/keyboard-shortcuts';
	import { m } from '$lib/paraglide/messages';

	let { onclose }: { onclose: () => void } = $props();

	const title = m.pages_help_title();

	const groups: Group[] = [
		{
			title: m.pages_help_group_phrases(),
			shortcuts: [
				{ alternatives: [appShortcuts.selectPhrase], label: m.pages_help_apply_selection() }
			]
		},
		{
			title: m.pages_help_group_steps(),
			shortcuts: [
				{
					alternatives: [{ key: '[' }, { key: ']' }],
					label: m.pages_help_prev_next_step()
				},
				{
					alternatives: [appShortcuts.switchStudent],
					label: m.composer_help_switch_student()
				},
				{
					alternatives: [{ key: 'ArrowUp' }, { key: 'ArrowDown' }],
					label: m.composer_help_navigate_lists()
				},
				{
					alternatives: [appShortcuts.openSettings],
					label: m.composer_help_open_settings()
				},
				{ alternatives: [{ key: '?' }], label: m.pages_help_show() },
				{ alternatives: [appShortcuts.cancel], label: m.composer_help_dismiss() }
			]
		}
	];
</script>

<ShortcutHelpDialog {title} {groups} {onclose} />
