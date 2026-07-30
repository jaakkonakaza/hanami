<script lang="ts">
	import KeyRoundIcon from '@lucide/svelte/icons/key-round';
	import LoaderCircleIcon from '@lucide/svelte/icons/loader-circle';
	import Alert from '$lib/components/Alert.svelte';
	import lockupDark from '$lib/assets/hanami-lockup-dark.svg';
	import lockupLight from '$lib/assets/hanami-lockup-light.svg';
	import { m } from '$lib/paraglide/messages';
	import { useTokenGate } from '$lib/stores/token-gate.svelte';
	import { loadCourseCatalogPage } from '../course-catalog.remote';
	import type { CourseConfigurationDiscovery } from '../course-configuration-models';
	import { orderedCourses } from '../model/course-catalog';
	import {
		canCreateCourse,
		mergeCatalogCourses,
		mergeCatalogEntries,
		type ConfiguredCourseSource,
		type CourseCatalogChunk,
		type CourseCatalogCursors
	} from '../model/course-catalog-page';
	import type { FrontCourse } from '../model/course';
	import CourseCatalogFooter from './CourseCatalogFooter.svelte';
	import CourseCatalogList from './CourseCatalogList.svelte';
	import { getOptionalToastState } from '$lib/stores/toast.svelte';
	import { onDestroy } from 'svelte';
	import { goto } from '$app/navigation';
	import { resolve } from '$app/paths';

	export type CourseCatalogData = {
		aplusUrl: string;
		courses: FrontCourse[];
		discovery: CourseConfigurationDiscovery[];
		configuredCourses: ConfiguredCourseSource[];
		cursors: CourseCatalogCursors;
		signedIn: boolean;
		site: { github: string | null; docs: string | null; license: string; version: string };
		ltiError?: string | null;
		ltiRequestId?: string;
	};

	type CatalogSource = Pick<
		CourseCatalogData,
		'courses' | 'discovery' | 'configuredCourses' | 'cursors' | 'signedIn'
	>;

	type CatalogState = CourseCatalogChunk & { source: CatalogSource };

	type CatalogRequest = CatalogState;

	let { data }: { data: CourseCatalogData } = $props();
	const tokenGate = useTokenGate();
	const toast = getOptionalToastState();
	let catalogState = $state.raw<CatalogState | null>(null);
	const currentCatalogState = $derived(
		catalogState && isCurrentCatalogSource(catalogState.source) ? catalogState : null
	);
	const catalogCourses = $derived(currentCatalogState?.courses ?? data.courses);
	const discovery = $derived(currentCatalogState?.discovery ?? data.discovery);
	const configuredCourses = $derived(
		currentCatalogState?.configuredCourses ?? data.configuredCourses
	);
	const cursors = $derived(currentCatalogState?.cursors ?? data.cursors);
	const signedIn = $derived(currentCatalogState?.signedIn ?? data.signedIn);
	let activeRequest = $state.raw<CatalogRequest | null>(null);
	const loading = $derived(activeRequest !== null && isCurrentCatalogSource(activeRequest.source));
	const courses = $derived(orderedCourses(catalogCourses));
	const canAddCourse = $derived(canCreateCourse(signedIn, discovery, cursors.discovery));
	const hasMore = $derived(Object.values(cursors).some((cursor) => cursor !== null));
	let active = true;
	onDestroy(() => {
		active = false;
	});

	function isCurrentCatalogSource(source: CatalogSource): boolean {
		return (
			source.courses === data.courses &&
			source.discovery === data.discovery &&
			source.configuredCourses === data.configuredCourses &&
			source.cursors === data.cursors &&
			source.signedIn === data.signedIn
		);
	}

	async function loadMoreCourses(): Promise<void> {
		if (loading) return;
		const request: CatalogRequest = {
			source: {
				courses: data.courses,
				discovery: data.discovery,
				configuredCourses: data.configuredCourses,
				cursors: data.cursors,
				signedIn: data.signedIn
			},
			courses: catalogCourses,
			discovery,
			configuredCourses,
			cursors,
			signedIn
		};
		activeRequest = request;
		try {
			const page = await loadCourseCatalogPage({
				cursors: request.cursors,
				reset: false,
				search: '',
				signedIn: request.signedIn
			});
			if (!active || activeRequest !== request || !isCurrentCatalogSource(request.source)) {
				return;
			}
			catalogState = {
				source: request.source,
				courses: mergeCatalogCourses(request.courses, page.courses),
				discovery: mergeCatalogEntries(request.discovery, page.discovery),
				configuredCourses: mergeCatalogEntries(request.configuredCourses, page.configuredCourses),
				cursors: page.cursors,
				signedIn: page.signedIn
			};
		} catch {
			if (!active || activeRequest !== request || !isCurrentCatalogSource(request.source)) {
				return;
			}
			toast?.error(m.home_courses_load_failed_title(), m.home_courses_load_failed_body());
		} finally {
			if (activeRequest === request) activeRequest = null;
		}
	}

	function ltiErrorText(reason: string): string {
		if (reason === 'not_configured') return m.settings_lti_not_configured();
		if (reason === 'disabled') return m.home_lti_error_disabled();
		if (reason === 'noapi') return m.home_lti_error_noapi();
		if (reason === 'nonce') return m.home_lti_error_nonce();
		if (reason === 'key') return m.home_lti_error_key();
		if (reason === 'sigmethod') return m.home_lti_error_sigmethod();
		if (reason === 'signature') return m.home_lti_error_signature();
		if (reason === 'malformed') return m.home_lti_error_malformed();
		if (reason === 'token') return m.home_lti_error_token();
		return m.home_lti_error_generic({ reason });
	}
</script>

<svelte:head><title>Hanami</title></svelte:head>

<div class="flex min-h-dvh flex-col">
	<main class="mx-auto flex w-full max-w-3xl flex-1 flex-col px-6 pt-14 md:pt-20">
		<header class="mb-10 md:mb-14">
			<h1>
				<img
					src={lockupLight}
					alt="Hanami"
					width="69"
					height="34"
					class="h-24 w-auto md:h-28 dark:hidden"
				/>
				<img
					src={lockupDark}
					alt="Hanami"
					width="69"
					height="34"
					class="hidden h-24 w-auto md:h-28 dark:block"
				/>
			</h1>
			<p class="mt-4 max-w-md text-surface-700 dark:text-surface-400">{m.app_description()}</p>
		</header>

		{#if data.ltiError}
			<Alert tone="error" class="mb-6">
				<p class="font-medium">
					{m.home_lti_error_title()}
					<code class="rounded bg-error-100 px-1 py-0.5 text-xs dark:bg-error-900/60"
						>{data.ltiError}</code
					>
				</p>
				<p class="mt-1">{ltiErrorText(data.ltiError)}</p>
				{#if data.ltiRequestId}
					<p class="mt-1 text-sm">{m.error_request_id({ requestId: data.ltiRequestId })}</p>
				{/if}
			</Alert>
		{/if}

		<CourseCatalogList
			{courses}
			{signedIn}
			{canAddCourse}
			onAddCourse={() => void goto(resolve('/courses/new'))}
		/>

		{#if hasMore}
			<div class="mt-5 flex justify-center">
				<button
					type="button"
					class="btn preset-tonal"
					disabled={loading}
					onclick={() => void loadMoreCourses()}
				>
					{#if loading}
						<LoaderCircleIcon class="size-4 animate-spin" aria-hidden="true" />
						{m.home_courses_loading()}
					{:else}
						{m.home_courses_load_more()}
					{/if}
				</button>
			</div>
		{/if}

		{#if !signedIn}
			<div class="mt-auto pt-12">
				<button
					type="button"
					onclick={() => (tokenGate.show = true)}
					class="-ml-2 inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-xs text-surface-700 hover:bg-surface-100 hover:text-surface-900 dark:text-surface-400 dark:hover:bg-surface-800 dark:hover:text-surface-100"
				>
					<KeyRoundIcon class="size-3.5" />
					{m.home_token_disclosure()}
				</button>
			</div>
		{/if}
	</main>
	<CourseCatalogFooter site={data.site} />
</div>
