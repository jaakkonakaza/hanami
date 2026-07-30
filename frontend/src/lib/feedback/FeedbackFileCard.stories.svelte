<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { LineData } from '$lib/files/highlight-model';
	import FeedbackFileCard from './FeedbackFileCard.svelte';

	const code: LineData = {
		paletteId: 'feedback-story',
		palette: [
			{
				colorDark: undefined,
				colorLight: undefined,
				colorGithubDark: undefined,
				colorGithubLight: undefined,
				colorCatppuccinLatte: undefined,
				colorCatppuccinMocha: undefined
			}
		],
		lines: [
			{ line: 1, isTemplate: false, tokens: [{ text: 'def greet(name):', style: 0 }] },
			{ line: 2, isTemplate: false, tokens: [{ text: '    return f"Hello, {name}!"', style: 0 }] }
		]
	};

	const { Story } = defineMeta({
		title: 'Feedback/File card',
		component: FeedbackFileCard,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-[48rem] max-w-[94vw] gap-5">
		<FeedbackFileCard filename="src/greeting.py" annotations={[]} {code} />
		<FeedbackFileCard filename="src/missing.py" annotations={[]} code="missing" />
		<FeedbackFileCard
			filename="tests/test_greeting.py"
			annotations={[]}
			code="loading"
			defaultExpanded={false}
		/>
	</div>
</Story>
