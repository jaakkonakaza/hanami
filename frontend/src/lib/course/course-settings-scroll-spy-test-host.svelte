<script lang="ts">
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';
	import { courseSettingsScrollSpy } from './course-settings-scroll-spy';

	const sectionIds = [
		'settings-general',
		'settings-templates',
		'settings-tags',
		'settings-graders',
		'settings-integration',
		'settings-deletion'
	] as const;
	const heights = ['h-[28rem]', 'h-[34rem]', 'h-[12rem]', 'h-[48rem]', 'h-[16rem]', 'h-[8rem]'];
	let activeId = $state<string>(sectionIds[0]);
</script>

<output class="fixed top-0 left-0 z-10 bg-surface-50-950 p-2" data-testid="active-section">
	{activeId}
</output>

<div class="fixed inset-0 flex flex-col">
	<ScrollRegion class="pt-[80px]">
		<div
			use:courseSettingsScrollSpy={{
				sectionIds,
				lockedId: null,
				onactive: (id) => (activeId = id),
				onsettled: () => undefined
			}}
		>
			{#each sectionIds as id, index (id)}
				<section class={heights[index]}>
					<h2 {id}>{id}</h2>
				</section>
			{/each}
		</div>
	</ScrollRegion>
</div>
