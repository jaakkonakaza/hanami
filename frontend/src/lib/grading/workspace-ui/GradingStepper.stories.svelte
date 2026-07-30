<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { GradingStep } from './steps';
	import GradingStepper from './GradingStepper.svelte';

	const steps: GradingStep[] = [
		{
			kind: 'category',
			index: 0,
			category: { id: 'correctness', title: { en: 'Correctness' }, maxPoints: 6, phrases: [] }
		},
		{
			kind: 'category',
			index: 1,
			category: { id: 'quality', title: { en: 'Code quality' }, maxPoints: 4, phrases: [] }
		},
		{
			kind: 'category',
			index: 2,
			category: { id: 'testing', title: { en: 'Testing' }, maxPoints: 3, phrases: [] }
		},
		{ kind: 'finalize', index: 3 }
	];

	const { Story } = defineMeta({
		title: 'Grading/Grading stepper',
		component: GradingStepper,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="In progress" asChild>
	<div class="p-4">
		<GradingStepper
			{steps}
			active={1}
			done={[true, false, false, false]}
			lang="en"
			onStep={() => undefined}
		/>
	</div>
</Story>

<Story name="Finalize" asChild>
	<div class="p-4">
		<GradingStepper
			{steps}
			active={3}
			done={[true, true, true, false]}
			lang="en"
			onStep={() => undefined}
		/>
	</div>
</Story>
