<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import LanguageVariantControl from './LanguageVariantControl.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Language variant control',
		component: LanguageVariantControl,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Picks which language variant of a rubric text a surface edits or shows. Use `comfortable` where the control stands on its own, such as the rubric editor header, and `compact` inside a dense toolbar such as the grading phrase bank. Pass `missing` to mark the languages that still lack required text.'
				}
			}
		}
	});
</script>

<Story name="Comfortable" asChild>
	<div
		class="grid justify-items-start gap-5 rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<LanguageVariantControl
			label="Rubric language"
			languages={['en', 'fi']}
			value="en"
			onchange={() => undefined}
		/>
		<LanguageVariantControl
			label="Feedback language"
			languages={['en', 'fi', 'sv']}
			value="fi"
			onchange={() => undefined}
		/>
	</div>
</Story>

<Story name="Compact" asChild>
	<div
		class="grid justify-items-start gap-5 rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<LanguageVariantControl
			label="Rubric language"
			languages={['en', 'fi']}
			value="en"
			density="compact"
			onchange={() => undefined}
		/>
		<LanguageVariantControl
			label="Feedback language"
			languages={['en', 'fi', 'sv']}
			value="fi"
			density="compact"
			onchange={() => undefined}
		/>
	</div>
</Story>

<Story name="Missing required text" asChild>
	<div
		class="grid justify-items-start gap-5 rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<LanguageVariantControl
			label="Rubric language"
			languages={['en', 'fi', 'sv']}
			value="en"
			missing={new Set(['fi', 'sv'])}
			onchange={() => undefined}
		/>
		<LanguageVariantControl
			label="Rubric language"
			languages={['en', 'fi', 'sv']}
			value="en"
			density="compact"
			missing={new Set(['fi', 'sv'])}
			onchange={() => undefined}
		/>
	</div>
</Story>
