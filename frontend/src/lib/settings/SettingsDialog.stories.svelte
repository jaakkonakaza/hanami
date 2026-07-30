<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import SettingsDialogHarness from './SettingsDialogHarness.svelte';
	import { EMPTY_USER_PREFERENCES } from './preferences';

	const { Story } = defineMeta({
		title: 'Settings/Settings dialog',
		component: SettingsDialogHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Authenticated" asChild>
	<SettingsDialogHarness
		preferences={EMPTY_USER_PREFERENCES}
		me={{
			userId: 7,
			username: 'teacher',
			fullName: 'Test Teacher',
			email: null
		}}
	/>
</Story>

<Story name="Anonymous" asChild>
	<SettingsDialogHarness preferences={EMPTY_USER_PREFERENCES} me={null} />
</Story>
