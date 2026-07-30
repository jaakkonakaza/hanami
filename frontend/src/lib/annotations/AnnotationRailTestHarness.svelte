<script lang="ts">
	import AnnotationRail, { type AnnotationRailEntry } from './AnnotationRail.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from './annotation-navigation.svelte';

	type Entry = AnnotationRailEntry & { text: string };
	const navigation = provideAnnotationNavigation(new AnnotationNavigationController());
	let focused = $state('');
	let entries = $state<Entry[]>([
		{ id: 'a', text: 'First', focus: (position) => (focused = `first-${position ?? 'end'}`) },
		{ id: 'b', text: 'Second', focus: (position) => (focused = `second-${position ?? 'end'}`) }
	]);

	function replaceEntry() {
		entries = [
			{ id: 'a', text: 'Updated', focus: () => (focused = 'updated') },
			{ id: 'b', text: 'Second', focus: (position) => (focused = `second-${position ?? 'end'}`) }
		];
	}
</script>

{#snippet content(entry: Entry)}
	<p>{entry.text}</p>
	<div contenteditable="true" role="textbox" aria-label={`Editor ${entry.text}`}>{entry.text}</div>
{/snippet}

<button type="button" onclick={replaceEntry}>Replace</button>
<button type="button" onclick={() => void navigation.revealRailEntry('a', { focus: true })}>
	Focus entry
</button>
<output>{focused}</output>
<AnnotationRail label="Questions" {entries} {content} />
