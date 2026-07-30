<script lang="ts">
	import { Navbar, setNavbar } from '$lib/navbar/navbar.svelte';
	import AppShell from '$lib/workspace/AppShell.svelte';
	import Page from './+page.svelte';
	import type { PageData } from './$types';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import { ThemeState, setThemeState } from '$lib/stores/theme.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import WorkspaceNavbarPresenter from '$lib/navbar/WorkspaceNavbarPresenter.svelte';
	import { provideWorkspaceNavbarTarget } from '$lib/navbar/workspace-navbar-context.svelte';
	import { createUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { untrack } from 'svelte';

	let { data, markdownMode = false }: { data: PageData; markdownMode?: boolean } = $props();
	setNavbar(new Navbar());
	provideWorkspaceNavbarTarget();
	setSaveStatusState(new SaveStatusState());
	setThemeState(new ThemeState());
	setToastState(new ToastState());
	createCommentEditorPreferences(untrack(() => markdownMode));
	createUserPreferencesState(untrack(() => data.preferences));
</script>

<AppShell>
	{#snippet chrome()}
		<header
			class="flex h-14 min-w-0 shrink-0 items-center overflow-x-clip bg-primary-200 px-2 font-display"
		>
			{#if data.workspaceNavbar?.kind === 'review'}
				<WorkspaceNavbarPresenter data={data.workspaceNavbar} part="actions" />
			{/if}
			<div class="min-w-2 grow"></div>
			<div class="flex items-center gap-2">
				{#if data.workspaceNavbar?.kind === 'review'}
					<WorkspaceNavbarPresenter data={data.workspaceNavbar} part="tools" />
				{/if}
			</div>
		</header>
	{/snippet}
	<Page {data} />
</AppShell>
