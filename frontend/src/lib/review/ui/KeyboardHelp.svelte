<script lang="ts">
	import ShortcutHelpDialog, { type Group } from '$lib/components/ShortcutHelpDialog.svelte';
	import { shortcuts as appShortcuts } from '$lib/utils/keyboard-shortcuts';
	import { m } from '$lib/paraglide/messages';

	let { onclose }: { onclose: () => void } = $props();

	const title = m.composer_help_title();

	const groups: Group[] = [
		{
			title: m.composer_help_group_navigation(),
			shortcuts: [
				{ alternatives: [appShortcuts.switchStudent], label: m.composer_help_switch_student() },
				{ alternatives: [appShortcuts.quickOpen], label: m.composer_help_go_to_file() },
				{ alternatives: [{ key: '/' }], label: m.composer_help_focus_filter() },
				{
					alternatives: [{ key: 'ArrowUp' }, { key: 'ArrowDown' }],
					label: m.composer_help_navigate_lists()
				},
				{ alternatives: [appShortcuts.cancel], label: m.composer_help_dismiss() },
				{
					alternatives: [appShortcuts.openSettings],
					label: m.composer_help_open_settings()
				},
				{ alternatives: [{ key: '?' }], label: m.composer_help_show() }
			]
		},
		{
			title: m.composer_help_group_document(),
			shortcuts: [
				{ alternatives: [appShortcuts.editSarif], label: m.document_sarif_view() },
				{ alternatives: [appShortcuts.undo], label: m.composer_help_undo() },
				{ alternatives: [appShortcuts.redo], label: m.composer_help_redo() },
				{
					alternatives: [appShortcuts.moveUp, appShortcuts.moveDown],
					label: m.composer_help_move_block()
				},
				{ alternatives: [appShortcuts.confirm], label: m.composer_help_activate_row() }
			]
		},
		{
			title: m.composer_help_group_review(),
			shortcuts: [{ alternatives: [], label: m.composer_help_highlight() }]
		}
	];
</script>

<ShortcutHelpDialog {title} {groups} {onclose} />
