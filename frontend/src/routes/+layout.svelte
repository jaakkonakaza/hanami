<script lang="ts">
	import '../app.css';
	import '$lib/stores/theme.svelte';
	import favicon from '$lib/assets/favicon.svg';
	import faviconDark from '$lib/assets/favicon-dark.svg';
	import hanamiHeader from '$lib/assets/hanami-header.svg';
	import ArrowLeftIcon from '@lucide/svelte/icons/arrow-left';
	import SettingsIcon from '@lucide/svelte/icons/settings';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import { createTokenGate } from '$lib/stores/token-gate.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import { ThemeState, setThemeState } from '$lib/stores/theme.svelte';
	import AppToaster from '$lib/components/AppToaster.svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import { Navbar, setNavbar } from '$lib/navbar/navbar.svelte';
	import { resolveNavbarBackHref } from '$lib/navbar/navbar';
	import { isPublicPath } from '$lib/auth/public-paths';
	import { navigating, page } from '$app/state';
	import { afterNavigate, goto } from '$app/navigation';
	import { resolve } from '$app/paths';
	import SaveStatusIndicator from '$lib/components/SaveStatusIndicator.svelte';
	import { m } from '$lib/paraglide/messages';
	import { setShortcutPlatform } from '$lib/utils/shortcut-platform.svelte';
	import { createUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { onDestroy, onMount, untrack } from 'svelte';
	import NavigationProgress from '$lib/components/NavigationProgress.svelte';
	import { handleShortcut, hasOpenDialog, shortcuts } from '$lib/utils/keyboard-shortcuts';
	import { createSessionEvents } from '$lib/auth/session-events.svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import { isMarkdownModeEnabled } from '$lib/settings/preferences';
	import { cn, navbarIconButton } from '$lib/utils/tailwind';
	import TokenGate from '$lib/auth/TokenGate.svelte';
	import AppShell from '$lib/workspace/AppShell.svelte';
	import { provideViewport } from '$lib/workspace/viewport.svelte';
	import WorkspaceNavbarPresenter from '$lib/navbar/WorkspaceNavbarPresenter.svelte';
	import { provideWorkspaceNavbarTarget } from '$lib/navbar/workspace-navbar-context.svelte';
	import NavbarCrumbButton from '$lib/navbar/NavbarCrumbButton.svelte';
	import NavbarCrumbLink from '$lib/navbar/NavbarCrumbLink.svelte';
	import NavbarSeparator from '$lib/navbar/NavbarSeparator.svelte';
	import SettingsDialog from '$lib/settings/SettingsDialog.svelte';

	let { data, children } = $props();
	setShortcutPlatform(() => data.isMac);
	const userPreferences = createUserPreferencesState(untrack(() => data.preferences));
	provideViewport(untrack(() => data.viewport));
	const tokenGate = createTokenGate();
	const saveStatus = setSaveStatusState(new SaveStatusState());
	const toast = setToastState(new ToastState());
	const theme = setThemeState(new ThemeState());
	const sessionEvents = createSessionEvents();
	const commentEditorPreferences = createCommentEditorPreferences(
		isMarkdownModeEnabled(untrack(() => data.preferences))
	);
	const stopSessionEvents = sessionEvents.listen(() => {
		void goto(resolve('/'), { invalidateAll: true });
	});
	let hadSession = untrack(() => data.me !== null);
	$effect(() => {
		const hasSession = data.me !== null;
		if (hadSession && !hasSession) sessionEvents.publish('invalid-session');
		hadSession = hasSession;
	});
	onDestroy(() => {
		stopSessionEvents();
		sessionEvents.dispose();
		theme.dispose();
		toast.clear();
	});

	$effect(() => {
		userPreferences.replacePreferences(data.preferences);
		commentEditorPreferences.markdownMode = isMarkdownModeEnabled(data.preferences);
	});

	const isLanding = $derived(page.url.pathname === '/');
	const isStandalone = $derived(isPublicPath(page.url.pathname));
	const navigationPending = $derived(navigating.to !== null);
	let showSettings = $state(false);
	let hydrated = $state(false);
	onMount(() => {
		hydrated = true;
	});

	const navbar = setNavbar(new Navbar());
	const workspaceNavbarTarget = provideWorkspaceNavbarTarget();
	const back = $derived(page.data.navbarBack);
	const backHref = $derived(resolveNavbarBackHref(back, page.data.course, page.url.pathname));
	const workspaceNavbar = $derived(page.data.workspaceNavbar);
	const effectiveWorkspaceNavbar = $derived.by(() => {
		const controller = workspaceNavbarTarget.controller;
		return controller?.kind === workspaceNavbar?.kind ? controller : workspaceNavbar;
	});
	const workspaceOwnsMobileTitle = $derived(
		workspaceNavbar?.kind === 'review' ||
			workspaceNavbar?.kind === 'grading-submissions' ||
			workspaceNavbar?.kind === 'rubric-editor' ||
			(effectiveWorkspaceNavbar?.kind === 'new-course' && effectiveWorkspaceNavbar.selected) ||
			(effectiveWorkspaceNavbar?.kind === 'staff-feedback' &&
				effectiveWorkspaceNavbar.selectedStudentId !== null)
	);
	const workspaceRendersMobileTitle = $derived(
		workspaceNavbar?.kind === 'review' ||
			workspaceNavbar?.kind === 'rubric-editor' ||
			(effectiveWorkspaceNavbar?.kind === 'new-course' && effectiveWorkspaceNavbar.selected) ||
			(effectiveWorkspaceNavbar?.kind === 'staff-feedback' &&
				effectiveWorkspaceNavbar.selectedStudentId !== null)
	);
	const workspaceShowsSaveStatus = $derived(
		workspaceNavbar?.kind === 'review' ||
			workspaceNavbar?.kind === 'grading-workspace' ||
			workspaceNavbar?.kind === 'code-question'
	);

	let showGate = $derived(data.signin);

	afterNavigate(() => {
		saveStatus.reset();
	});

	let lastSaveStatus = saveStatus.value;
	$effect(() => {
		const current = saveStatus.value;
		if (current === 'error' && lastSaveStatus !== 'error') {
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		}
		lastSaveStatus = current;
	});

	const blocked = $derived(data.me === null && !isPublicPath(page.url.pathname));
	const aplusUrl = $derived(page.data.aplusUrl ?? data.aplusUrl);

	function goBack() {
		if (window.history.length > 1) {
			window.history.back();
		} else {
			goto(resolve('/'));
		}
	}

	function handleWindowKeydown(event: KeyboardEvent) {
		if (event.defaultPrevented || hasOpenDialog(document)) return;
		handleShortcut(event, shortcuts.openSettings, () => (showSettings = true));
	}

	function showKeyboardHelp() {
		const open = navbar.keyboardHelp;
		showSettings = false;
		queueMicrotask(() => open?.());
	}
</script>

<svelte:window onkeydown={handleWindowKeydown} />

<svelte:head>
	<link rel="icon" href="/favicon.ico" sizes="32x32" />
	<link rel="icon" href={favicon} type="image/svg+xml" media="(prefers-color-scheme: light)" />
	<link rel="icon" href={faviconDark} type="image/svg+xml" media="(prefers-color-scheme: dark)" />
	<link rel="apple-touch-icon" href="/apple-touch-icon.png" />
	<title>Hanami</title>
	<meta name="description" content={m.app_description()} />
</svelte:head>

<NavigationProgress active={navigationPending} belowNavbar={!isStandalone} />

{#snippet shell()}
	{#if blocked}
		<TokenGate
			ltiFailed={!!data.ltiError}
			{aplusUrl}
			onsessionchanged={() => sessionEvents.publish('session-changed')}
		/>
	{:else}
		{@render children?.()}
		{#if data.me === null && (showGate || tokenGate.show)}
			<TokenGate
				ltiFailed={!!data.ltiError}
				{aplusUrl}
				onclose={() => {
					showGate = false;
					tokenGate.show = false;
				}}
				onsessionchanged={() => sessionEvents.publish('session-changed')}
			/>
		{/if}
	{/if}
{/snippet}

{#if isStandalone}
	{#if isLanding}
		<div class="fixed top-3 right-3 z-40 flex items-center gap-2">
			<button
				type="button"
				disabled={!hydrated}
				onclick={() => (showSettings = true)}
				aria-label={m.nav_settings()}
				title={m.nav_settings()}
				class={cn(
					navbarIconButton,
					'disabled:cursor-wait disabled:opacity-50 dark:text-surface-400 dark:hover:bg-surface-800 dark:hover:text-surface-100'
				)}
			>
				<SettingsIcon class="size-4" />
			</button>
		</div>
	{/if}
	{@render shell()}
{:else}
	<AppShell>
		{#snippet chrome()}
			<header
				class="z-50 flex h-14 min-w-0 shrink-0 items-center overflow-x-clip bg-primary-200 pr-3 pl-2 font-display text-surface-900"
				data-app-navbar
			>
				{#if back}
					{#if 'history' in back}
						<button
							type="button"
							onclick={goBack}
							aria-label={back.label}
							title={back.label}
							data-navbar-back
							class={cn(navbarIconButton, 'lg:hidden')}
						>
							<ArrowLeftIcon class="size-5" />
						</button>
					{:else}
						<a
							href={back.mobileHref ?? '/'}
							aria-label={back.mobileHref ? back.label : m.error_back_home()}
							title={back.mobileHref ? back.label : m.error_back_home()}
							data-sveltekit-preload-data="off"
							data-navbar-back
							class={cn(navbarIconButton, 'lg:hidden')}
						>
							<ArrowLeftIcon class="size-5" />
						</a>
						{#if !workspaceOwnsMobileTitle && !back.hideMobileCourseTitle}
							<NavbarCrumbLink separator={false} href={backHref ?? back.href} class="lg:hidden">
								<span class="block max-w-40 truncate text-sm font-medium" data-mobile-course-title
									>{back.label}</span
								>
							</NavbarCrumbLink>
						{/if}
					{/if}
				{/if}
				<a
					href="/"
					data-sveltekit-preload-data="off"
					data-navbar-home
					class={back ? 'hidden lg:block' : ''}
				>
					<h1 class="gap-2 p-2 text-xl font-semibold">
						<img src={hanamiHeader} alt="Hanami" width="103" height="28" class="h-6 w-auto" />
					</h1></a
				>
				{#if back}
					<NavbarSeparator visibility="always" class="hidden lg:block" />
					{#if 'history' in back}
						<NavbarCrumbButton separator={false} onclick={goBack} class="hidden lg:flex">
							{back.label}
						</NavbarCrumbButton>
					{:else}
						<NavbarCrumbLink
							separator={false}
							href={backHref ?? back.href}
							class="hidden lg:flex"
							data-navbar-course
						>
							{back.label}
						</NavbarCrumbLink>
					{/if}
				{/if}
				{#if back && workspaceNavbar && workspaceRendersMobileTitle}
					<div class="min-w-0 lg:hidden">
						<WorkspaceNavbarPresenter data={workspaceNavbar} part="mobile-title" />
					</div>
				{/if}
				{#if workspaceNavbar}
					<WorkspaceNavbarPresenter data={workspaceNavbar} part="actions" />
				{/if}
				<div class="min-w-2 grow"></div>
				<div class="flex items-center gap-1">
					{#if workspaceShowsSaveStatus}
						<SaveStatusIndicator />
					{/if}
					{#if workspaceNavbar}
						<WorkspaceNavbarPresenter data={workspaceNavbar} part="tools" />
					{/if}
					<AppTooltip text={m.nav_settings()} placement="bottom">
						{#snippet trigger(attributes)}
							<span {...attributes} class="inline-flex">
								<button
									type="button"
									disabled={!hydrated}
									tabindex={0}
									onclick={() => (showSettings = true)}
									aria-label={m.nav_settings()}
									class={cn(navbarIconButton, 'disabled:cursor-wait disabled:opacity-50')}
								>
									<SettingsIcon class="size-4" />
								</button>
							</span>
						{/snippet}
					</AppTooltip>
				</div>
			</header>
		{/snippet}
		{@render shell()}
	</AppShell>
{/if}

{#if showSettings}
	<SettingsDialog
		me={data.me}
		onclose={() => (showSettings = false)}
		onsignedout={() => sessionEvents.publish('signed-out')}
		onshowkeyboardshortcuts={navbar.keyboardHelp ? showKeyboardHelp : undefined}
	/>
{/if}

<AppToaster />
