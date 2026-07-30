<script lang="ts">
	import Loader from '@lucide/svelte/icons/loader';
	import Search from '@lucide/svelte/icons/search';
	import X from '@lucide/svelte/icons/x';
	import { Avatar } from '@skeletonlabs/skeleton-svelte';
	import { onDestroy } from 'svelte';
	import type { AplusUserTag as AplusUserTagData } from '$lib/aplus/user-tags';
	import AplusUserTag from '$lib/aplus/UserTag.svelte';
	import AplusUserTagDot from '$lib/aplus/UserTagDot.svelte';
	import UserTagFilterBar from '$lib/aplus/UserTagFilterBar.svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import Kbd from '$lib/components/Kbd.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { studentAvatarClass } from '$lib/components/avatar';
	import type {
		StaffFeedbackStudent,
		StudentPointsState
	} from '$lib/feedback/model/staff-feedbacks';
	import { m } from '$lib/paraglide/messages';
	import { debounced } from '$lib/utils/debounce';
	import { ListNavigation } from '$lib/utils/list-navigation.svelte';
	import { shortcuts } from '$lib/utils/keyboard-shortcuts';
	import { initials } from '$lib/utils/name';
	import { formatNumber } from '$lib/utils/number';
	import { cn } from '$lib/utils/tailwind';
	import { MAX_STUDENT_SEARCH_QUERY_CHARS } from '$lib/course/student-search';

	let {
		students,
		total,
		query,
		isSearching,
		hasSearchError,
		selectedStudent,
		userTags,
		baseFilterSlugs,
		activeTags,
		loadingAll,
		canShowAll,
		searchRequired,
		pointsForStudent,
		onquery,
		onclearSearch,
		ontoggleTag,
		onshowAll,
		onretry,
		onselect,
		onopenDocuments,
		onloadPoints
	}: {
		students: StaffFeedbackStudent[];
		total: number;
		query: string;
		isSearching: boolean;
		hasSearchError: boolean;
		selectedStudent: StaffFeedbackStudent | null;
		userTags: AplusUserTagData[];
		baseFilterSlugs: string[];
		activeTags: string[];
		loadingAll: boolean;
		canShowAll: boolean;
		searchRequired: boolean;
		pointsForStudent: (studentId: number) => StudentPointsState;
		onquery: (value: string) => void;
		onclearSearch: () => void;
		ontoggleTag: (slug: string) => void;
		onshowAll: () => void;
		onretry: () => void;
		onselect: (student: StaffFeedbackStudent) => void;
		onopenDocuments: (student: StaffFeedbackStudent) => void;
		onloadPoints: (studentId: number) => void;
	} = $props();

	const tagsBySlug = $derived(new Map(userTags.map((tag) => [tag.slug, tag])));
	let activeStudentId = $state<number | null>(null);
	let searchFocused = $state(false);
	let searchInput: HTMLInputElement | undefined;
	let hoverStudent = $state<StaffFeedbackStudent | null>(null);
	let focusFrame = 0;
	const hoverStudentPoints = $derived(
		hoverStudent ? pointsForStudent(hoverStudent.id) : { isPending: false, isError: false }
	);
	let typeaheadBuffer = '';

	const activeVisibleStudentId = $derived.by(() => {
		if (activeStudentId !== null && students.some((student) => student.id === activeStudentId)) {
			return activeStudentId;
		}
		if (selectedStudent && students.some((student) => student.id === selectedStudent.id)) {
			return selectedStudent.id;
		}
		return students[0]?.id ?? null;
	});

	const searchNavigation = new ListNavigation({
		count: () => students.length,
		optionId: (index) => `students-search-option-${index}`,
		onSelect: (index) => {
			const student = students[index];
			if (student) onselect(student);
		},
		onActiveChange: (index) => {
			const student = students[index];
			if (student) activeStudentId = student.id;
		}
	});

	const resetTypeahead = debounced(() => (typeaheadBuffer = ''), 500);

	onDestroy(() => {
		resetTypeahead.cancel();
		if (focusFrame) cancelAnimationFrame(focusFrame);
	});

	function captureSearchInput(node: HTMLInputElement) {
		searchInput = node;
		return () => {
			if (searchInput === node) searchInput = undefined;
		};
	}

	function focusSelector(selector: string) {
		cancelAnimationFrame(focusFrame);
		const target = document.querySelector<HTMLElement>(selector);
		if (target) target.focus();
		else {
			focusFrame = requestAnimationFrame(() => {
				focusFrame = 0;
				document.querySelector<HTMLElement>(selector)?.focus();
			});
		}
	}

	export function focusSearch() {
		searchInput?.focus();
	}

	export function focusStudent(studentId: number) {
		activeStudentId = studentId;
		focusSelector(`[data-student-id="${CSS.escape(String(studentId))}"]`);
	}

	function onSearchFocus() {
		searchFocused = true;
		const index = students.findIndex((student) => student.id === activeVisibleStudentId);
		searchNavigation.reset(Math.max(0, index));
	}

	function handleSearchKeydown(event: KeyboardEvent) {
		if (
			event.key === 'ArrowDown' &&
			!event.metaKey &&
			!event.ctrlKey &&
			!event.altKey &&
			students.length > 0
		) {
			event.preventDefault();
			const studentId = activeVisibleStudentId;
			if (studentId !== null) focusStudent(studentId);
			return;
		}
		searchNavigation.onkeydown(event);
	}

	function typeaheadToStudent(char: string, currentStudentId: number) {
		resetTypeahead();
		typeaheadBuffer += char.toLowerCase();
		if (students.length === 0) return;
		const currentIndex = Math.max(
			0,
			students.findIndex((student) => student.id === currentStudentId)
		);
		const repeatedCharacter = [...typeaheadBuffer].every(
			(character) => character === typeaheadBuffer[0]
		);
		const prefix = repeatedCharacter ? typeaheadBuffer[0] : typeaheadBuffer;
		const start = repeatedCharacter ? currentIndex + 1 : currentIndex;
		for (let offset = 0; offset < students.length; offset += 1) {
			const student = students[(start + offset) % students.length];
			if (student.name.toLowerCase().startsWith(prefix)) {
				focusStudent(student.id);
				return;
			}
		}
	}

	function handleStudentKeydown(event: KeyboardEvent, currentStudentId: number) {
		const studentIds = students.map((student) => student.id);
		const currentIndex = studentIds.indexOf(currentStudentId);
		if (currentIndex === -1) return;
		if (event.key === 'ArrowRight') {
			event.preventDefault();
			const student = students[currentIndex];
			if (student) onopenDocuments(student);
		} else if (event.key === 'ArrowDown') {
			event.preventDefault();
			focusStudent(studentIds[Math.min(currentIndex + 1, studentIds.length - 1)]);
		} else if (event.key === 'ArrowUp') {
			event.preventDefault();
			focusStudent(studentIds[Math.max(currentIndex - 1, 0)]);
		} else if (event.key === 'Home') {
			event.preventDefault();
			focusStudent(studentIds[0]);
		} else if (event.key === 'End') {
			event.preventDefault();
			focusStudent(studentIds[studentIds.length - 1]);
		} else if (
			event.key.length === 1 &&
			event.key !== ' ' &&
			!event.metaKey &&
			!event.ctrlKey &&
			!event.altKey
		) {
			event.preventDefault();
			typeaheadToStudent(event.key, currentStudentId);
		}
	}

	function tagNames(student: StaffFeedbackStudent): string {
		return student.tagSlugs.map((slug) => tagsBySlug.get(slug)?.name ?? slug).join(', ');
	}
</script>

<div
	class="sticky top-0 z-10 -mx-4 border-b border-surface-300-700 bg-surface-50-950 px-4 pb-2 md:static md:mx-0 md:border-b-0 md:bg-transparent md:px-5 md:pt-4 dark:md:bg-transparent"
>
	<div class="group relative">
		{#if isSearching}
			<Loader
				class="absolute top-1/2 left-3 size-4 -translate-y-1/2 animate-spin text-surface-700"
			/>
		{:else}
			<Search class="absolute top-1/2 left-3 size-4 -translate-y-1/2 text-surface-700" />
		{/if}
		<input
			{@attach captureSearchInput}
			type="text"
			maxlength={MAX_STUDENT_SEARCH_QUERY_CHARS}
			value={query}
			oninput={(event) => onquery(event.currentTarget.value)}
			onkeydown={handleSearchKeydown}
			onfocus={onSearchFocus}
			onblur={() => (searchFocused = false)}
			placeholder={m.students_search_placeholder()}
			class="input bg-surface-50-950 py-2 pr-12 pl-9"
			aria-label={m.students_search_placeholder()}
			role="combobox"
			aria-expanded="true"
			aria-controls="students-listbox"
			aria-autocomplete="list"
			aria-activedescendant={searchFocused ? searchNavigation.activeId : undefined}
		/>
		<div class="pointer-events-none absolute top-1/2 right-2 flex -translate-y-1/2 items-center">
			<Kbd
				shortcut={shortcuts.switchStudent}
				class={cn('pointer-coarse:hidden', query && 'group-focus-within:hidden group-hover:hidden')}
			/>
			{#if query}
				<button
					type="button"
					tabindex={-1}
					onmousedown={(event) => event.preventDefault()}
					onclick={() => {
						onclearSearch();
						searchNavigation.reset();
						searchInput?.focus();
					}}
					class="pointer-events-auto hidden size-7 items-center justify-center text-surface-700 transition-colors group-focus-within:flex group-hover:flex hover:text-surface-900 dark:text-surface-700 dark:hover:text-surface-100 pointer-coarse:flex"
					aria-label={m.students_clear()}
				>
					<X class="size-4" aria-hidden="true" />
				</button>
			{/if}
		</div>
	</div>
	<UserTagFilterBar
		id="student-tag-filter"
		tags={userTags}
		baseSlugs={baseFilterSlugs}
		activeSlugs={activeTags}
		onToggle={ontoggleTag}
		class="pt-2"
		comboboxClass="min-w-44 flex-1"
	/>
</div>

<div class="md:min-h-0 md:flex-1 md:overflow-y-auto md:px-3 md:pb-4">
	<div class="pb-4 text-xs text-surface-700 md:px-2 md:pt-1">
		{m.students_showing({ shown: students.length, total })}
	</div>
	{#if hasSearchError && !isSearching}
		<div
			class="flex items-center justify-between gap-3 px-2 pb-4 text-sm text-error-700-300"
			role="alert"
		>
			<span>{m.students_search_failed()}</span>
			<button type="button" class="btn shrink-0 preset-tonal btn-sm" onclick={onretry}>
				{m.common_retry()}
			</button>
		</div>
	{:else if query.trim() && !isSearching && students.length === 0}
		<p class="px-2 pb-4 text-sm text-surface-700 dark:text-surface-400">
			{m.students_no_results({ query: query.trim() })}
		</p>
	{/if}
	<ul id="students-listbox" role="listbox" aria-label={m.students_title()} class="space-y-0.5 px-0">
		{#each students as student, index (student.id)}
			{@const isSelected = selectedStudent?.id === student.id}
			<li role="presentation" class={cn(isSelected && 'z-10 md:sticky md:inset-y-0')}>
				<AppTooltip
					placement="right"
					openDelay={500}
					contentClass="max-w-72 border-surface-300-700 bg-surface-50-950 p-3 text-surface-900-100"
					onOpenChange={(open) => {
						if (open) {
							hoverStudent = student;
							onloadPoints(student.id);
						} else if (hoverStudent?.id === student.id) hoverStudent = null;
					}}
				>
					{#snippet trigger(attributes)}
						<div {...attributes}>
							<button
								type="button"
								role="option"
								id={`students-search-option-${index}`}
								data-student-id={student.id}
								tabindex={activeVisibleStudentId === student.id ? 0 : -1}
								onclick={() => onselect(student)}
								onfocus={() => (activeStudentId = student.id)}
								onpointerenter={() => searchNavigation.setActive(index)}
								onkeydown={(event) => handleStudentKeydown(event, student.id)}
								class={cn(
									'flex w-full items-center gap-3 rounded-lg px-2 py-2.5 text-left focus-visible:inset-ring-2 focus-visible:inset-ring-focus-ring focus-visible:outline-none md:px-3',
									isSelected
										? 'bg-primary-100 shadow-sm dark:bg-primary-950'
										: 'hover:bg-surface-200/70 dark:hover:bg-surface-800/60',
									searchFocused &&
										index === searchNavigation.activeIndex &&
										'bg-surface-200/70 dark:bg-surface-800/60'
								)}
								aria-selected={isSelected}
							>
								<Avatar class={cn(studentAvatarClass, 'size-10')}>
									<Avatar.Fallback>{initials(student.name)}</Avatar.Fallback>
								</Avatar>
								<span class="min-w-0 flex-1">
									<span
										class={cn(
											'truncate font-medium',
											isSelected
												? 'text-surface-950 dark:text-surface-100'
												: 'dark:text-surface-100'
										)}
									>
										{student.name}
									</span>
									<span class="block truncate text-xs text-surface-700 dark:text-surface-400">
										{student.email}
									</span>
								</span>
								{#if student.tagSlugs.length > 0}
									<span
										class="flex shrink-0 items-center gap-1"
										role="img"
										aria-label={tagNames(student)}
									>
										{#each student.tagSlugs as slug (slug)}
											<AplusUserTagDot tag={tagsBySlug.get(slug)} />
										{/each}
									</span>
								{/if}
							</button>
						</div>
					{/snippet}
					{#snippet content()}
						{#if hoverStudent?.id === student.id}
							<div class="space-y-1.5">
								<div class="font-medium">{student.name}</div>
								{#if student.email}<div class="text-surface-700 dark:text-surface-400">
										{student.email}
									</div>{/if}
								{#if student.tagSlugs.length > 0}
									<div class="flex flex-wrap items-center gap-1">
										{#each student.tagSlugs as slug (slug)}
											{@const tag = tagsBySlug.get(slug)}
											<AplusUserTag {tag} label={tag?.name ?? slug} />
										{/each}
									</div>
								{/if}
								{#if hoverStudentPoints.isPending}
									<SkeletonBar class="h-4 w-32 animate-pulse rounded-full" />
								{:else if hoverStudentPoints.data}
									<div class="flex flex-wrap items-center gap-1.5">
										<span class="text-surface-600 dark:text-surface-500"
											>{m.students_points_label()}</span
										>
										<span class="font-medium"
											>{formatNumber(hoverStudentPoints.data.points)}&thinsp;/&thinsp;{formatNumber(
												hoverStudentPoints.data.maxPoints
											)}</span
										>
										{#each hoverStudentPoints.data.difficulties as entry (entry.difficulty)}
											<span
												class="rounded-full bg-surface-200/60 px-2 py-0.5 whitespace-nowrap dark:bg-surface-800/50"
											>
												{entry.difficulty}
												<span class="font-medium"
													>{formatNumber(entry.points)}&thinsp;/&thinsp;{formatNumber(
														entry.maxPoints
													)}</span
												>
											</span>
										{/each}
									</div>
								{:else if hoverStudentPoints.isError}
									<div class="text-surface-600 dark:text-surface-500">
										{m.students_points_unavailable()}
									</div>
								{/if}
							</div>
						{/if}
					{/snippet}
				</AppTooltip>
			</li>
		{/each}
	</ul>
	{#if canShowAll}
		<button
			type="button"
			onclick={onshowAll}
			disabled={loadingAll}
			class="flex w-full items-center justify-center gap-2 rounded-lg px-3 py-2.5 text-sm text-surface-700 transition-colors hover:bg-surface-200/70 disabled:opacity-50 dark:text-surface-400 dark:hover:bg-surface-800/60"
		>
			{#if loadingAll}<Loader class="size-4 animate-spin" aria-hidden="true" />{/if}
			{m.students_show_all({ total })}
		</button>
	{:else if searchRequired}
		<p class="px-3 py-2.5 text-center text-sm text-surface-700 dark:text-surface-400">
			{m.students_search_more_hint()}
		</p>
	{/if}
</div>
