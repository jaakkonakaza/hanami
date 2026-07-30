<script lang="ts">
	import FileTextIcon from '@lucide/svelte/icons/file-text';
	import GaugeIcon from '@lucide/svelte/icons/gauge';
	import MessageCircleIcon from '@lucide/svelte/icons/message-circle';
	import MoreHorizontalIcon from '@lucide/svelte/icons/more-horizontal';
	import UserIcon from '@lucide/svelte/icons/user';
	import TableHeader from './TableHeader.svelte';

	type SortKey = 'student' | 'title' | 'comments' | 'points';

	let sortKey = $state<SortKey>('title');
	let direction = $state<'asc' | 'desc'>('asc');
	let activeKey = $state<SortKey>('title');

	function toggleSort(key: SortKey) {
		if (sortKey === key) direction = direction === 'asc' ? 'desc' : 'asc';
		else {
			sortKey = key;
			direction = key === 'comments' || key === 'points' ? 'desc' : 'asc';
		}
	}
</script>

<table class="w-[36rem] table-fixed">
	<thead>
		<tr>
			<TableHeader
				label="Student"
				direction={sortKey === 'student' ? direction : null}
				active={activeKey === 'student'}
				onsort={() => toggleSort('student')}
				onactive={() => (activeKey = 'student')}
			>
				{#snippet icon(iconClass)}<UserIcon class={iconClass} aria-hidden="true" />{/snippet}
			</TableHeader>
			<TableHeader
				label="Title"
				direction={sortKey === 'title' ? direction : null}
				active={activeKey === 'title'}
				onsort={() => toggleSort('title')}
				onactive={() => (activeKey = 'title')}
			>
				{#snippet icon(iconClass)}<FileTextIcon class={iconClass} aria-hidden="true" />{/snippet}
			</TableHeader>
			<TableHeader
				label="Comments"
				direction={sortKey === 'comments' ? direction : null}
				active={activeKey === 'comments'}
				onsort={() => toggleSort('comments')}
				onactive={() => (activeKey = 'comments')}
			>
				{#snippet icon(iconClass)}<MessageCircleIcon
						class={iconClass}
						aria-hidden="true"
					/>{/snippet}
			</TableHeader>
			<TableHeader
				label="Points"
				direction={sortKey === 'points' ? direction : null}
				active={activeKey === 'points'}
				onsort={() => toggleSort('points')}
				onactive={() => (activeKey = 'points')}
				align="right"
				class="w-24"
			>
				{#snippet icon(iconClass)}<GaugeIcon class={iconClass} aria-hidden="true" />{/snippet}
			</TableHeader>
			<TableHeader label="Actions" labelVisibility="never">
				{#snippet icon(iconClass)}<MoreHorizontalIcon
						class={iconClass}
						aria-hidden="true"
					/>{/snippet}
			</TableHeader>
		</tr>
	</thead>
</table>
