<script lang="ts">
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';
	import { tick } from 'svelte';
	import { rubricScrollSpy } from './rubric-scroll-spy';

	let categoryIds = $state(['first', 'second', 'third', 'fourth']);
	let activeId = $state('first');
	let lockedId = $state<string | null>(null);

	async function jumpTo(id: string) {
		activeId = id;
		lockedId = id;
		await tick();
		document.querySelector(`[data-category-id="${id}"]`)?.scrollIntoView({
			behavior: 'smooth',
			block: 'start'
		});
	}
</script>

<div class="fixed top-0 left-0 z-10 flex gap-2 bg-surface-50-950 p-2">
	<button type="button">Focus anchor</button>
	<button type="button" onclick={() => void jumpTo('third')}>Jump to third</button>
	<button type="button" onclick={() => void jumpTo('fourth')}>Jump to fourth</button>
	<button type="button" onclick={() => (categoryIds = categoryIds.filter((id) => id !== 'second'))}>
		Remove second
	</button>
	<output data-testid="active-category">{activeId}</output>
	<output data-testid="locked-category">{lockedId ?? ''}</output>
</div>

<div style="position: fixed; inset: 0; display: flex; flex-direction: column">
	<ScrollRegion class="pt-[80px]">
		<div
			data-testid="scroll-root"
			use:rubricScrollSpy={{
				categoryIds,
				lockedId,
				onactive: (id) => (activeId = id),
				onsettled: () => (lockedId = null)
			}}
		>
			<main>
				{#each categoryIds as id (id)}
					<section
						data-category-id={id}
						class={id === 'fourth'
							? 'h-[64px] scroll-mt-[80px] border border-surface-300-700'
							: 'h-[32rem] scroll-mt-[80px] border border-surface-300-700'}
					>
						<button type="button" data-rubric-category-trigger>{id}</button>
					</section>
				{/each}
			</main>
			<div class="h-screen" aria-hidden="true"></div>
		</div>
	</ScrollRegion>
</div>
