<script lang="ts">
	import { goto } from '$app/navigation';
	import { resolve } from '$app/paths';
	import CircleUserRoundIcon from '@lucide/svelte/icons/circle-user-round';
	import Code2Icon from '@lucide/svelte/icons/code-2';
	import LanguagesIcon from '@lucide/svelte/icons/languages';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import LogOutIcon from '@lucide/svelte/icons/log-out';
	import KeyboardIcon from '@lucide/svelte/icons/keyboard';
	import MonitorIcon from '@lucide/svelte/icons/monitor';
	import MoonIcon from '@lucide/svelte/icons/moon';
	import PanelRightIcon from '@lucide/svelte/icons/panel-right';
	import PaintbrushIcon from '@lucide/svelte/icons/paintbrush';
	import SettingsIcon from '@lucide/svelte/icons/settings';
	import SunIcon from '@lucide/svelte/icons/sun';
	import SunMoonIcon from '@lucide/svelte/icons/sun-moon';
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import SettingsToggleRow from '$lib/components/SettingsToggleRow.svelte';
	import CodeThemeSelect from '$lib/settings/CodeThemeSelect.svelte';
	import { revokeBrowserSession } from '$lib/auth/signout';
	import { DARK_CODE_THEMES, LIGHT_CODE_THEMES } from '$lib/settings/code-themes';
	import { m } from '$lib/paraglide/messages';
	import { locales, getLocale, setLocale } from '$lib/paraglide/runtime';
	import {
		EMPTY_USER_PREFERENCES,
		isCommentRailEnabled,
		isMarkdownModeEnabled,
		isPointerSelectionCommentCreationEnabled,
		ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
		shouldCollapseTemplateBlocks,
		type UserPreferencesPatch
	} from '$lib/settings/preferences';
	import { saveUserPreferences } from '$lib/settings/preferences.remote';
	import { saveFilterPreferences } from '$lib/settings/save-preferences';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import type { Me } from '$lib/auth/session';
	import { getThemeState, type CodeThemeMode, type ThemeMode } from '$lib/stores/theme.svelte';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { useCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		me,
		onclose,
		onsignedout,
		onshowkeyboardshortcuts
	}: {
		me: Me | null;
		onclose: () => void;
		onsignedout?: () => void;
		onshowkeyboardshortcuts?: () => void;
	} = $props();
	type AnnotationWorkspacePreferenceKey =
		| 'commentRail'
		| 'pointerSelectionComments'
		| 'collapseTemplateBlocks'
		| 'markdownMode';

	const currentLocale = getLocale();
	const userPreferences = getUserPreferencesState();
	const theme = getThemeState();
	const toast = getToastState();
	const commentEditorPreferences = useCommentEditorPreferences();
	let savingAnnotationWorkspace = $state(false);
	let signingOut = $state(false);
	let pendingPreferenceSaves = $state(0);
	let preferenceSaveStatus = $state<'idle' | 'saving' | 'saved' | 'error'>('idle');
	let preferenceSaveFailed = false;
	const commentRailEnabled = $derived(
		isCommentRailEnabled(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES)
	);
	const pointerSelectionCommentsEnabled = $derived(
		isPointerSelectionCommentCreationEnabled(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES)
	);
	const collapseTemplateBlocks = $derived(
		shouldCollapseTemplateBlocks(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES)
	);
	const markdownMode = $derived(
		isMarkdownModeEnabled(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES)
	);
	const themeModeOptions = [
		{ value: 'system', label: m.settings_theme_system, icon: MonitorIcon },
		{ value: 'light', label: m.settings_theme_light, icon: SunIcon },
		{ value: 'dark', label: m.settings_theme_dark, icon: MoonIcon }
	] satisfies { value: ThemeMode; label: () => string; icon: typeof MonitorIcon }[];

	const controlClass = cn(segmentedControlClass, 'relative grid h-10 w-full');
	const itemClass = cn(segmentedItemClass, 'z-10 h-8 min-w-0 px-2 py-0 text-sm');
	const itemTextClass = cn(segmentedItemTextClass, 'flex items-center justify-center gap-1.5');

	async function trackPreferenceSave(operation: () => Promise<unknown>): Promise<boolean> {
		if (pendingPreferenceSaves === 0) preferenceSaveFailed = false;
		pendingPreferenceSaves += 1;
		preferenceSaveStatus = 'saving';
		try {
			await operation();
			return true;
		} catch (error) {
			preferenceSaveFailed = true;
			toast.error(m.toast_save_failed_title(), error instanceof Error ? error.message : undefined);
			return false;
		} finally {
			pendingPreferenceSaves -= 1;
			preferenceSaveStatus =
				pendingPreferenceSaves > 0 ? 'saving' : preferenceSaveFailed ? 'error' : 'saved';
		}
	}

	function persist(patch: UserPreferencesPatch) {
		if (!me) return;
		void trackPreferenceSave(() => saveUserPreferences(patch));
	}

	async function chooseLocale(locale: (typeof locales)[number]) {
		if (me) await trackPreferenceSave(() => saveUserPreferences({ locale }));
		await setLocale(locale);
	}

	async function signOut() {
		if (signingOut) return;
		signingOut = true;
		let result: Awaited<ReturnType<typeof revokeBrowserSession>>;
		try {
			result = await revokeBrowserSession();
		} catch {
			toast.error(m.settings_sign_out_failed_title(), m.settings_sign_out_failed());
			signingOut = false;
			return;
		}
		onsignedout?.();
		onclose();
		try {
			await goto(resolve('/'), { invalidateAll: true });
		} finally {
			signingOut = false;
			if (result === 'incomplete') {
				toast.error(m.settings_sign_out_incomplete_title(), m.settings_sign_out_incomplete());
			}
		}
	}

	async function updateAnnotationWorkspacePreference(
		key: AnnotationWorkspacePreferenceKey,
		enabled: boolean
	) {
		if (!me || savingAnnotationWorkspace) return;
		const previous = annotationWorkspacePreference(key);
		const next = setAnnotationWorkspacePreference(key, enabled);
		savingAnnotationWorkspace = true;
		const saved = await trackPreferenceSave(() =>
			saveFilterPreferences(ANNOTATION_WORKSPACE_PREFERENCE_SCOPE, next)
		);
		if (!saved) setAnnotationWorkspacePreference(key, previous);
		savingAnnotationWorkspace = false;
	}

	function setAnnotationWorkspacePreference(
		key: AnnotationWorkspacePreferenceKey,
		value: boolean
	): Record<string, unknown> {
		const current =
			userPreferences?.preferences.filters[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE] ?? {};
		const next = {
			...current,
			[key]: value
		};
		userPreferences?.setFilterScope(ANNOTATION_WORKSPACE_PREFERENCE_SCOPE, next);
		if (key === 'markdownMode') commentEditorPreferences.markdownMode = value;
		return next;
	}

	function annotationWorkspacePreference(key: AnnotationWorkspacePreferenceKey): boolean {
		switch (key) {
			case 'commentRail':
				return commentRailEnabled;
			case 'pointerSelectionComments':
				return pointerSelectionCommentsEnabled;
			case 'collapseTemplateBlocks':
				return collapseTemplateBlocks;
			case 'markdownMode':
				return markdownMode;
		}
	}
</script>

<AppDialog
	title={m.settings_title()}
	{onclose}
	showClose
	size="lg"
	bodyClass="space-y-7 p-5 sm:p-6"
>
	{#snippet icon()}
		<SettingsIcon class="size-4" />
	{/snippet}
	{#snippet headerActions()}
		{#if me && preferenceSaveStatus !== 'idle'}
			<span
				data-testid="preference-save-status"
				class="shrink-0 text-xs text-surface-600-400"
				class:text-error-700-300={preferenceSaveStatus === 'error'}
				aria-live="polite"
			>
				{preferenceSaveStatus === 'saving'
					? m.common_saving()
					: preferenceSaveStatus === 'error'
						? m.common_save_failed()
						: m.common_saved()}
			</span>
		{/if}
	{/snippet}

	<section class="space-y-4" aria-labelledby="settings-appearance">
		<div>
			<h3
				id="settings-appearance"
				class="flex items-center gap-2 font-display text-base font-semibold dark:text-surface-100"
			>
				<PaintbrushIcon class="size-4 text-surface-600-400" aria-hidden="true" />
				{m.settings_appearance()}
			</h3>
			<p class="mt-1 text-sm text-surface-600-400">{m.settings_appearance_hint()}</p>
		</div>

		<div class="grid gap-4 rounded-2xl bg-surface-100-900 p-4 sm:grid-cols-2">
			<SegmentedControl
				value={theme.mode}
				onValueChange={(details) => {
					if (details.value) {
						theme.setMode(details.value as ThemeMode);
						persist({ themeMode: theme.mode });
					}
				}}
			>
				<SegmentedControl.Label class="mb-2 flex items-center gap-2 text-sm font-medium">
					<SunMoonIcon class="size-4 text-surface-600-400" aria-hidden="true" />
					{m.settings_theme()}
				</SegmentedControl.Label>
				<SegmentedControl.Control class={cn(controlClass, 'grid-cols-3')}>
					<SegmentedControl.Indicator class={segmentedIndicatorClass} />
					{#each themeModeOptions as option (option.value)}
						{@const Icon = option.icon}
						<SegmentedControl.Item value={option.value} class={itemClass}>
							<SegmentedControl.ItemText class={itemTextClass}>
								<Icon class="size-3.5 shrink-0" aria-hidden="true" />
								<span class="truncate text-xs">{option.label()}</span>
							</SegmentedControl.ItemText>
							<SegmentedControl.ItemHiddenInput />
						</SegmentedControl.Item>
					{/each}
				</SegmentedControl.Control>
			</SegmentedControl>

			<SegmentedControl
				value={theme.codeMode}
				onValueChange={(details) => {
					if (details.value) {
						theme.setCodeMode(details.value as CodeThemeMode);
						persist({ codeThemeMode: theme.codeMode });
					}
				}}
			>
				<SegmentedControl.Label class="mb-2 flex items-center gap-2 text-sm font-medium">
					<Code2Icon class="size-4 text-surface-600-400" aria-hidden="true" />
					{m.settings_code_color_scheme()}
				</SegmentedControl.Label>
				<SegmentedControl.Control class={cn(controlClass, 'grid-cols-3')}>
					<SegmentedControl.Indicator class={segmentedIndicatorClass} />
					{#each themeModeOptions as option (option.value)}
						{@const Icon = option.icon}
						<SegmentedControl.Item value={option.value} class={itemClass}>
							<SegmentedControl.ItemText class={itemTextClass}>
								<Icon class="size-3.5 shrink-0" aria-hidden="true" />
								<span class="truncate text-xs">{option.label()}</span>
							</SegmentedControl.ItemText>
							<SegmentedControl.ItemHiddenInput />
						</SegmentedControl.Item>
					{/each}
				</SegmentedControl.Control>
			</SegmentedControl>
		</div>

		<div class="grid gap-4 sm:grid-cols-2">
			<CodeThemeSelect
				label={m.settings_code_light_theme()}
				previewLabel={m.settings_code_theme_preview({ theme: theme.lightCodeTheme })}
				mode="light"
				value={theme.lightCodeTheme}
				options={LIGHT_CODE_THEMES}
				onchange={(value) => {
					theme.setLightCodeTheme(value as typeof theme.lightCodeTheme);
					persist({ lightCodeTheme: theme.lightCodeTheme });
				}}
			/>
			<CodeThemeSelect
				label={m.settings_code_dark_theme()}
				previewLabel={m.settings_code_theme_preview({ theme: theme.darkCodeTheme })}
				mode="dark"
				value={theme.darkCodeTheme}
				options={DARK_CODE_THEMES}
				onchange={(value) => {
					theme.setDarkCodeTheme(value as typeof theme.darkCodeTheme);
					persist({ darkCodeTheme: theme.darkCodeTheme });
				}}
			/>
		</div>
	</section>

	{#if me}
		<section class="space-y-3" aria-labelledby="settings-review-layout">
			<div>
				<h3
					id="settings-review-layout"
					class="flex items-center gap-2 font-display text-base font-semibold dark:text-surface-100"
				>
					<PanelRightIcon class="size-4 text-surface-600-400" aria-hidden="true" />
					{m.settings_review_layout()}
				</h3>
			</div>
			<div class="divide-y divide-surface-300-700 overflow-hidden rounded-2xl bg-surface-100-900">
				<SettingsToggleRow
					id="settings-comment-rail"
					label={m.settings_comment_rail()}
					hint={m.settings_comment_rail_hint()}
					checked={commentRailEnabled}
					disabled={savingAnnotationWorkspace}
					onCheckedChange={(checked) =>
						void updateAnnotationWorkspacePreference('commentRail', checked)}
				/>
				<SettingsToggleRow
					id="settings-pointer-selection-comments"
					label={m.settings_pointer_selection_comments()}
					hint={m.settings_pointer_selection_comments_hint()}
					checked={pointerSelectionCommentsEnabled}
					disabled={savingAnnotationWorkspace}
					onCheckedChange={(checked) =>
						void updateAnnotationWorkspacePreference('pointerSelectionComments', checked)}
				/>
				<SettingsToggleRow
					id="settings-collapse-template-blocks"
					label={m.settings_collapse_template_blocks()}
					hint={m.settings_collapse_template_blocks_hint()}
					checked={collapseTemplateBlocks}
					disabled={savingAnnotationWorkspace}
					onCheckedChange={(checked) =>
						void updateAnnotationWorkspacePreference('collapseTemplateBlocks', checked)}
				/>
				<SettingsToggleRow
					id="settings-markdown-mode"
					label={m.editor_markdown_mode()}
					hint={m.settings_markdown_mode_hint()}
					checked={markdownMode}
					disabled={savingAnnotationWorkspace}
					onCheckedChange={(checked) =>
						void updateAnnotationWorkspacePreference('markdownMode', checked)}
				/>
			</div>
			{#if onshowkeyboardshortcuts}
				<button
					type="button"
					onclick={onshowkeyboardshortcuts}
					class="-ml-2 btn btn-sm hover:preset-tonal"
				>
					<KeyboardIcon class="size-4" aria-hidden="true" />
					{m.composer_help_button()}
				</button>
			{/if}
		</section>
	{/if}

	<div class="grid gap-5 border-t border-surface-300-700 pt-6 sm:grid-cols-2">
		<SegmentedControl
			value={currentLocale}
			onValueChange={(details) => {
				if (details.value) void chooseLocale(details.value as (typeof locales)[number]);
			}}
		>
			<SegmentedControl.Label
				class="mb-2 flex items-center gap-2 text-sm font-medium text-surface-600"
			>
				<LanguagesIcon class="size-4" aria-hidden="true" />
				{m.nav_language()}
			</SegmentedControl.Label>
			<SegmentedControl.Control class={cn(controlClass, 'grid-cols-2')}>
				<SegmentedControl.Indicator class={segmentedIndicatorClass} />
				{#each locales as locale (locale)}
					<SegmentedControl.Item value={locale} class={itemClass}>
						<SegmentedControl.ItemText class={segmentedItemTextClass}>
							{locale.toUpperCase()}
						</SegmentedControl.ItemText>
						<SegmentedControl.ItemHiddenInput />
					</SegmentedControl.Item>
				{/each}
			</SegmentedControl.Control>
		</SegmentedControl>

		{#if me}
			<section class="flex h-full flex-col">
				<h3 class="mb-2 flex items-center gap-2 text-sm font-medium text-surface-600">
					<CircleUserRoundIcon class="size-4" aria-hidden="true" />
					{m.settings_account()}
				</h3>
				<div class="mt-auto flex h-10 items-center justify-between gap-3">
					<p class="min-w-0 truncate text-sm dark:text-surface-300">
						{m.settings_signed_in_as({ name: me.fullName ?? me.username })}
					</p>
					<button
						type="button"
						onclick={signOut}
						class="btn shrink-0 preset-tonal-error btn-sm"
						disabled={signingOut}
					>
						{#if signingOut}
							<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
						{:else}
							<LogOutIcon class="size-4" aria-hidden="true" />
						{/if}
						{m.nav_sign_out()}
					</button>
				</div>
			</section>
		{/if}
	</div>
</AppDialog>
