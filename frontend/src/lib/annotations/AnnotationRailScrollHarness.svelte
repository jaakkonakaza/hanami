<script lang="ts">
	import AnnotationRail, { type AnnotationRailEntry } from './AnnotationRail.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from './annotation-navigation.svelte';

	const navigation = provideAnnotationNavigation(new AnnotationNavigationController());

	const ids = ['a', 'b', 'c', 'd'];
	const entries: AnnotationRailEntry[] = ids.map((id) => ({ id }));

	/** Stands in for the source side publishing the scroller the rail should follow. */
	function sourcePane(node: HTMLElement) {
		navigation.sourceScroller = node;
		return () => {
			if (navigation.sourceScroller === node) navigation.sourceScroller = null;
		};
	}

	function source(node: HTMLElement, id: string) {
		return navigation.registerSource(id, {
			reveal: () => node.scrollIntoView({ block: 'center' }),
			viewportY: () => {
				const rect = node.getBoundingClientRect();
				return rect.height > 0 ? (rect.top + rect.bottom) / 2 : null;
			}
		});
	}
</script>

{#snippet content(entry: AnnotationRailEntry)}
	<p style="height: 400px">Comment {entry.id}</p>
{/snippet}

<div style="position: fixed; inset: 0; display: flex; height: 100vh">
	<div
		{@attach sourcePane}
		data-testid="source-pane"
		style="flex: 1; overflow-y: auto; height: 100vh"
	>
		{#each ids as id (id)}
			<div {@attach (node) => source(node, id)} style="height: 600px">Annotation {id}</div>
		{/each}
	</div>
	<div style="width: 300px; height: 100vh">
		<AnnotationRail label="Comments" {entries} {content} class="rail-under-test" />
	</div>
</div>
