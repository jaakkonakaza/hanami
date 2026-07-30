<script lang="ts">
	import CableIcon from '@lucide/svelte/icons/cable';
	import FileStackIcon from '@lucide/svelte/icons/files';
	import SlidersHorizontalIcon from '@lucide/svelte/icons/sliders-horizontal';
	import TagsIcon from '@lucide/svelte/icons/tags';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import UsersRoundIcon from '@lucide/svelte/icons/users-round';
	import { tick } from 'svelte';
	import { m } from '$lib/paraglide/messages';
	import { scrollBehavior, scrollToElement } from '$lib/utils/scroll';

	const courseSettingsSections = [
		{ id: 'settings-general', label: m.settings_general_title, icon: SlidersHorizontalIcon },
		{ id: 'settings-templates', label: m.settings_templates_title, icon: FileStackIcon },
		{ id: 'settings-tags', label: m.settings_tags_title, icon: TagsIcon },
		{ id: 'settings-graders', label: m.settings_graders_title, icon: UsersRoundIcon },
		{ id: 'settings-integration', label: m.settings_integration_title, icon: CableIcon },
		{ id: 'settings-deletion', label: m.settings_deletion_title, icon: Trash2Icon }
	];
	const newCourseSections = [
		{ id: 'new-course-general', label: m.settings_general_title, icon: SlidersHorizontalIcon },
		{ id: 'new-course-tags', label: m.settings_tags_title, icon: TagsIcon },
		{ id: 'new-course-graders', label: m.settings_graders_title, icon: UsersRoundIcon },
		{ id: 'new-course-integration', label: m.settings_integration_title, icon: CableIcon }
	];
	let {
		activeSectionId = 'settings-general',
		onselect = () => undefined,
		variant = 'settings'
	}: {
		activeSectionId?: string;
		onselect?: (id: string) => void;
		variant?: 'settings' | 'new-course';
	} = $props();
	const sections = $derived(variant === 'new-course' ? newCourseSections : courseSettingsSections);
	let nav = $state<HTMLElement | null>(null);

	async function revealSection(id: string): Promise<void> {
		await tick();
		const currentNav = nav;
		if (!currentNav || getComputedStyle(currentNav).overflowX !== 'auto') return;
		const button = currentNav.querySelector<HTMLElement>(`[data-settings-section="${id}"]`);
		if (!button) return;
		const navRect = currentNav.getBoundingClientRect();
		const buttonRect = button.getBoundingClientRect();
		const inset = 16;
		let left = currentNav.scrollLeft;
		if (buttonRect.left < navRect.left + inset) {
			left += buttonRect.left - navRect.left - inset;
		} else if (buttonRect.right > navRect.right - inset) {
			left += buttonRect.right - navRect.right + inset;
		} else {
			return;
		}
		currentNav.scrollTo({ left: Math.max(0, left), behavior: scrollBehavior() });
	}

	function goToSection(id: string): void {
		onselect(id);
		const currentNav = nav;
		const horizontal = currentNav && getComputedStyle(currentNav).overflowX === 'auto';
		scrollToElement(id, { offset: (horizontal ? currentNav.offsetHeight : 0) + 16 });
	}

	$effect(() => {
		void revealSection(activeSectionId);
	});
</script>

<div class="sticky top-0 z-20 min-w-0 md:self-start md:pt-3">
	<nav
		class="-mx-4 [scrollbar-width:none] overflow-x-auto overflow-y-hidden border-b border-surface-300-700 bg-surface-50-950/95 px-4 py-2 backdrop-blur md:mx-0 md:overflow-visible md:rounded-xl md:border md:p-2 [&::-webkit-scrollbar]:hidden"
		aria-label={m.settings_sections_navigation()}
		{@attach (node) => {
			nav = node;
			return () => {
				if (nav === node) nav = null;
			};
		}}
	>
		<ul class="flex min-w-max gap-1 md:min-w-0 md:flex-col">
			{#each sections as section (section.id)}
				{@const Icon = section.icon}
				<li>
					<button
						type="button"
						data-settings-section={section.id}
						aria-label={section.label()}
						title={section.label()}
						aria-current={section.id === activeSectionId ? 'location' : undefined}
						class={section.id === activeSectionId
							? 'relative flex h-9 w-full items-center justify-start rounded-lg bg-primary-100 px-3 text-left text-sm font-medium text-primary-950 transition-colors duration-200 ease-out motion-reduce:transition-none dark:bg-primary-950 dark:text-primary-100'
							: 'relative flex h-9 w-full items-center justify-start rounded-lg px-3 text-left text-sm text-surface-700-300 transition-colors duration-200 ease-out hover:bg-surface-100-900 hover:text-surface-950-50 motion-reduce:transition-none'}
						onclick={() => goToSection(section.id)}
						onfocus={() => void revealSection(section.id)}
					>
						<span
							class="pointer-events-none absolute top-1/2 left-3 flex size-4 -translate-y-1/2 items-center justify-center md:top-0 md:left-0 md:h-full md:w-[calc(3.5rem-2px-var(--spacing)*4)] md:translate-y-0"
							aria-hidden="true"
						>
							<Icon class="size-4 shrink-0" />
						</span>
						<span
							data-settings-section-label
							class="inline-block max-w-48 overflow-hidden pl-6 whitespace-nowrap opacity-100 transition-[max-width,opacity,padding,transform] duration-200 ease-out motion-reduce:transition-none md:max-w-0 md:-translate-x-1 md:pl-0 md:opacity-0 @5xl/settings-form:max-w-48 @5xl/settings-form:translate-x-0 @5xl/settings-form:pl-6 @5xl/settings-form:opacity-100"
						>
							{section.label()}
						</span>
					</button>
				</li>
			{/each}
		</ul>
	</nav>
</div>
