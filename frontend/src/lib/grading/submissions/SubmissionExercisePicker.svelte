<script lang="ts">
	import { goto } from '$app/navigation';
	import NavbarCombobox from '$lib/navbar/NavbarCombobox.svelte';
	import NavbarSeparator from '$lib/navbar/NavbarSeparator.svelte';
	import { m } from '$lib/paraglide/messages';

	let {
		slug,
		exerciseId,
		options
	}: {
		slug: string;
		exerciseId: number | null;
		options: { value: string; label: string }[];
	} = $props();
</script>

{#if options.length > 0}
	<div class="flex min-w-0 items-center overflow-hidden">
		<NavbarSeparator />
		<NavbarCombobox
			label={m.assignments_exercise()}
			placeholder={m.assignments_exercise()}
			{options}
			value={String(exerciseId ?? '')}
			onchange={(value) => void goto(`/${slug}/grading/submissions?exercise=${value}`)}
		/>
	</div>
{/if}
