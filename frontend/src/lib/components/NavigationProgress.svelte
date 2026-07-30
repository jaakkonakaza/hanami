<script lang="ts">
	let {
		active,
		belowNavbar = false,
		delay = 250
	}: { active: boolean; belowNavbar?: boolean; delay?: number } = $props();
</script>

{#if active}
	<div
		class="navigation-progress pointer-events-none fixed inset-x-0 z-[60] h-1 overflow-hidden bg-primary-100-900"
		class:top-14={belowNavbar}
		class:top-0={!belowNavbar}
		style:--navigation-progress-delay={`${delay}ms`}
		aria-hidden="true"
	>
		<div class="navigation-progress-bar h-full w-2/5 bg-primary-600-400"></div>
	</div>
{/if}

<style>
	.navigation-progress {
		opacity: 0;
		animation: navigation-progress-reveal 1ms linear var(--navigation-progress-delay) forwards;
	}

	.navigation-progress-bar {
		animation: navigation-progress 1.1s ease-in-out var(--navigation-progress-delay) infinite;
	}

	@keyframes navigation-progress-reveal {
		to {
			opacity: 1;
		}
	}

	@keyframes navigation-progress {
		0% {
			opacity: 1;
			transform: translateX(-100%);
		}
		100% {
			opacity: 1;
			transform: translateX(350%);
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.navigation-progress-bar {
			animation: none;
		}
	}
</style>
