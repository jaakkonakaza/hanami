<script lang="ts">
	import type { RubricType } from '$lib/grading/rubric-model';
	import { m } from '$lib/paraglide/messages';

	let {
		onchoose
	}: {
		onchoose: (type: RubricType) => void;
	} = $props();

	const options: { type: RubricType; name: () => string; description: () => string }[] = [
		{
			type: 'matrix',
			name: m.rubrics_type_matrix,
			description: m.rubrics_type_matrix_description
		},
		{
			type: 'points',
			name: m.rubrics_type_points,
			description: m.rubrics_type_points_description
		},
		{
			type: 'scale',
			name: m.rubrics_type_scale,
			description: m.rubrics_type_scale_description
		}
	];
</script>

<div class="mx-auto grid w-full max-w-4xl gap-4 text-left sm:grid-cols-3">
	{#each options as option (option.type)}
		<button
			type="button"
			onclick={() => onchoose(option.type)}
			class="rounded-xl border border-surface-300-700 p-5 text-left text-surface-900-100 hover:bg-surface-100 dark:hover:bg-surface-800"
		>
			<span class="flex items-center gap-3">
				<span
					class="flex size-9 shrink-0 items-center justify-center rounded-lg bg-surface-100-900"
				>
					{#if option.type === 'matrix'}
						<svg
							viewBox="0 0 24 24"
							fill="none"
							stroke="currentColor"
							stroke-width="1.5"
							stroke-linecap="round"
							stroke-linejoin="round"
							class="size-5"
							aria-hidden="true"
						>
							<rect x="3" y="3" width="8" height="8" rx="1.5" />
							<rect x="13" y="3" width="8" height="8" rx="1.5" />
							<rect x="3" y="13" width="8" height="8" rx="1.5" />
							<rect x="13" y="13" width="8" height="8" rx="1.5" />
						</svg>
					{:else if option.type === 'points'}
						<svg
							viewBox="0 0 24 24"
							fill="none"
							stroke="currentColor"
							stroke-width="1.5"
							stroke-linecap="round"
							stroke-linejoin="round"
							class="size-5"
							aria-hidden="true"
						>
							<path d="M5 6h3M5 12h3M5 18h3" />
							<path d="M11 6h8M11 12h8M11 18h8" />
						</svg>
					{:else}
						<svg
							viewBox="0 0 24 24"
							fill="none"
							stroke="currentColor"
							stroke-width="1.5"
							stroke-linecap="round"
							stroke-linejoin="round"
							class="size-5"
							aria-hidden="true"
						>
							<path d="M4 7h16M4 17h16" />
							<circle cx="9" cy="7" r="2" fill="currentColor" stroke="none" />
							<circle cx="15" cy="17" r="2" fill="currentColor" stroke="none" />
						</svg>
					{/if}
				</span>
				<span class="font-semibold">{option.name()}</span>
			</span>
			<span class="mt-3 block text-sm text-surface-700-300">{option.description()}</span>
		</button>
	{/each}
</div>
