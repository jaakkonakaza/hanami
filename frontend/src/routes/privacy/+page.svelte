<script lang="ts">
	import ArrowLeftIcon from '@lucide/svelte/icons/arrow-left';
	import { resolve } from '$app/paths';
	import { m } from '$lib/paraglide/messages';
	import type { PageData } from './$types';

	let { data }: { data: PageData } = $props();

	const title = $derived(`${m.privacy_title()} · Hanami`);

	type Section = { heading: string; bodies: string[]; contact?: { label: string; href: string } };

	const controller = $derived(data.controller);
	const sections: Section[] = $derived([
		{ heading: m.privacy_data_title(), bodies: [m.privacy_data_body()] },
		{ heading: m.privacy_token_title(), bodies: [m.privacy_token_body()] },
		{
			heading: m.privacy_storage_title(),
			bodies: [
				m.privacy_storage_review_body(),
				m.privacy_storage_grades_body(),
				m.privacy_storage_hanami_graded_body(),
				m.privacy_storage_questions_body(),
				m.privacy_storage_email_body(),
				m.privacy_storage_preferences_body(),
				m.privacy_storage_staff_body()
			]
		},
		{
			heading: m.privacy_controller_title(),
			bodies: [
				controller
					? m.privacy_controller_body({ controller: controller.name })
					: m.privacy_controller_unconfigured()
			],
			contact: controller ? { label: controller.contact, href: controller.contactHref } : undefined
		},
		{ heading: m.privacy_contact_title(), bodies: [m.privacy_contact_body()] }
	]);
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

<main class="mx-auto w-full max-w-2xl p-6 md:p-10">
	<a
		href={resolve('/')}
		class="mb-6 inline-flex items-center gap-1.5 text-sm text-surface-700 hover:text-surface-900 dark:text-surface-400 dark:hover:text-surface-100"
	>
		<ArrowLeftIcon class="size-4" />
		{m.error_back_home()}
	</a>
	<h1 class="mb-2 text-3xl font-semibold tracking-tight dark:text-surface-100">
		{m.privacy_title()}
	</h1>
	<p class="mb-8 text-surface-700 dark:text-surface-400">{m.privacy_intro()}</p>

	<div class="space-y-6">
		{#each sections as section (section.heading)}
			<section>
				<h2 class="mb-1 font-semibold text-surface-900-100">{section.heading}</h2>
				<div class="space-y-2 text-sm leading-relaxed text-surface-700 dark:text-surface-400">
					{#each section.bodies as body (body)}
						<p>{body}</p>
					{/each}
				</div>
				{#if section.contact}
					<p class="mt-1 text-sm">
						<a
							class="font-medium text-primary-900 hover:underline dark:text-primary-200"
							href={section.contact.href}>{section.contact.label}</a
						>
					</p>
				{/if}
			</section>
		{/each}
	</div>
</main>
