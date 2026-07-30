<script lang="ts">
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import Kbd from '$lib/components/Kbd.svelte';
	import { m } from '$lib/paraglide/messages';
	import { isEditableTarget } from '$lib/utils/keyboard-shortcuts';
	import { DigitSelect } from '$lib/utils/list-navigation.svelte';
	import { courseCatalogHref } from '../model/course-catalog';
	import type { FrontCourse } from '../model/course';
	import { onDestroy } from 'svelte';

	let {
		courses,
		signedIn,
		canAddCourse,
		onAddCourse,
		emptyTitle = m.home_no_courses_title(),
		emptyBody = m.home_no_courses_body()
	}: {
		courses: FrontCourse[];
		signedIn: boolean;
		canAddCourse: boolean;
		onAddCourse: () => void;
		emptyTitle?: string;
		emptyBody?: string;
	} = $props();

	const focusOrder = $derived(
		courses
			.map((course, index) => ({ index, href: courseCatalogHref(course, signedIn) }))
			.filter(({ href }) => href !== null)
	);
	const rowElements = $state<Record<number, HTMLAnchorElement>>({});
	let addCourseElement = $state<HTMLButtonElement | null>(null);
	const digitSelect = new DigitSelect({
		count: () => courses.length,
		onSelect: (index) => rowElements[index]?.focus()
	});
	onDestroy(() => digitSelect.dispose());

	function onKeydown(event: KeyboardEvent): void {
		if (event.metaKey || event.ctrlKey || event.altKey || event.repeat) return;
		if (isEditableTarget(event.target)) return;
		if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
			if (digitSelect.press(event.key)) event.preventDefault();
			return;
		}
		const target = event.target as HTMLElement | null;
		const nothingFocused =
			!target || target === document.body || target === document.documentElement;
		const rows = [
			...focusOrder.map(({ index }) => rowElements[index]).filter((row) => row !== undefined),
			...(addCourseElement ? [addCourseElement] : [])
		];
		const currentIndex = rows.findIndex((row) => row === document.activeElement);
		if (currentIndex === -1 && !nothingFocused) return;
		const direction = event.key === 'ArrowDown' ? 1 : -1;
		const nextIndex =
			currentIndex === -1
				? direction === 1
					? 0
					: rows.length - 1
				: Math.max(0, Math.min(currentIndex + direction, rows.length - 1));
		const next = rows[nextIndex];
		if (!next) return;
		event.preventDefault();
		next.focus();
	}
</script>

<svelte:window onkeydown={onKeydown} />

<section>
	<h2 class="mb-3 text-xl font-semibold dark:text-surface-100">{m.home_courses_title()}</h2>
	{#if courses.length === 0 && !canAddCourse}
		<EmptyState title={emptyTitle} body={emptyBody} />
	{:else}
		<ol
			class="-mx-3 [&>li+li]:relative [&>li+li]:after:absolute [&>li+li]:after:inset-x-2 [&>li+li]:after:top-0 [&>li+li]:after:h-px [&>li+li]:after:bg-surface-300-700"
		>
			{#each courses as course, index (course.id)}
				{@const href = courseCatalogHref(course, signedIn)}
				{@const number = String(index + 1).padStart(2, '0')}
				<li>
					{#if href !== null}
						<a
							{href}
							bind:this={rowElements[index]}
							data-sveltekit-preload-data={signedIn ? undefined : 'off'}
							data-sveltekit-reload={signedIn ? undefined : ''}
							class="group flex items-baseline gap-4 rounded-lg px-3 py-4 outline-none hover:bg-surface-100 focus-visible:bg-surface-100 focus-visible:inset-ring-2 focus-visible:inset-ring-focus-ring dark:hover:bg-surface-800 dark:focus-visible:bg-surface-800"
						>
							<Kbd
								shortcut={{ key: number }}
								class="block w-6 shrink-0 px-0 text-right font-display text-xs leading-normal font-bold text-logo-leaf select-none dark:text-primary-200"
							/>
							<span class="min-w-0 flex-1 truncate font-medium dark:text-surface-100"
								>{course.name}</span
							>
							<ChevronRightIcon
								class="size-4 shrink-0 self-center text-surface-400 transition-transform group-hover:translate-x-0.5 group-hover:text-surface-600 dark:group-hover:text-surface-300"
							/>
						</a>
					{:else}
						<div class="flex items-baseline gap-4 px-3 py-4 opacity-50">
							<span
								class="w-6 shrink-0 text-right font-display text-xs font-bold text-surface-700 select-none"
								>{number}</span
							>
							<span class="min-w-0 flex-1 truncate font-medium dark:text-surface-100"
								>{course.name}</span
							>
							{#if course.available === false}
								<span class="shrink-0 text-sm text-surface-800 italic dark:text-surface-400"
									><span aria-hidden="true">//</span>{m.home_not_available()}</span
								>
							{/if}
						</div>
					{/if}
				</li>
			{/each}
			{#if canAddCourse}
				<li>
					<button
						type="button"
						bind:this={addCourseElement}
						class="group flex w-full items-center gap-4 rounded-lg px-3 py-4 text-left outline-none hover:bg-surface-100 focus-visible:bg-surface-100 focus-visible:inset-ring-2 focus-visible:inset-ring-focus-ring dark:hover:bg-surface-800 dark:focus-visible:bg-surface-800"
						onclick={onAddCourse}
					>
						<span class="flex w-6 shrink-0 justify-end text-primary-700 dark:text-primary-400"
							><PlusIcon class="size-4" aria-hidden="true" /></span
						>
						<span class="min-w-0 flex-1 font-medium dark:text-surface-100"
							>{m.settings_add_course()}</span
						>
						<ChevronRightIcon
							class="size-4 shrink-0 text-surface-400 transition-transform group-hover:translate-x-0.5 group-hover:text-surface-600 dark:group-hover:text-surface-300"
						/>
					</button>
				</li>
			{/if}
		</ol>
	{/if}
</section>
