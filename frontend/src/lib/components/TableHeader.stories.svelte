<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CircleUserIcon from '@lucide/svelte/icons/circle-user';
	import CodeIcon from '@lucide/svelte/icons/code';
	import GaugeIcon from '@lucide/svelte/icons/gauge';
	import TableHeader from './TableHeader.svelte';

	const { Story } = defineMeta({
		title: 'Components/Table header',
		component: TableHeader,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Sort states" asChild>
	<div
		class="w-[44rem] max-w-[90vw] overflow-x-auto overflow-y-hidden rounded-xl border border-surface-300-700"
	>
		<table class="w-full border-collapse">
			<caption class="sr-only">Grading queue</caption>
			<thead>
				<tr>
					<TableHeader label="Student" direction="asc" active onsort={() => undefined}>
						{#snippet icon(className)}<CircleUserIcon class={className} />{/snippet}
					</TableHeader>
					<TableHeader label="Language" direction={null} onsort={() => undefined}>
						{#snippet icon(className)}<CodeIcon class={className} />{/snippet}
					</TableHeader>
					<TableHeader label="Points" direction="desc" align="right" onsort={() => undefined}>
						{#snippet icon(className)}<GaugeIcon class={className} />{/snippet}
					</TableHeader>
				</tr>
			</thead>
			<tbody class="text-sm">
				<tr>
					<td class="px-3 py-3">Ada Lovelace</td>
					<td class="px-3 py-3">Python</td>
					<td class="px-3 py-3 text-right">8/10</td>
				</tr>
			</tbody>
		</table>
	</div>
</Story>
