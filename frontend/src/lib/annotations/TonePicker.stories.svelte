<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, screen } from 'storybook/test';
	import TonePicker from './TonePicker.svelte';

	const { Story } = defineMeta({
		title: 'Annotations/Tone picker',
		component: TonePicker,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Selected tones" asChild>
	<div
		class="flex items-center gap-4 rounded-xl border border-surface-300-700 bg-surface-50-950 p-4"
	>
		<TonePicker value="good" onchange={() => undefined} />
		<TonePicker value="note" onchange={() => undefined} />
		<TonePicker value="improve" onchange={() => undefined} />
		<TonePicker value="info" choices={['info']} meaning="decorative" onchange={() => undefined} />
		<TonePicker value="good" disabled onchange={() => undefined} />
	</div>
</Story>

<Story
	name="Decorative color menu"
	tags={['interactive']}
	asChild
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(canvas.getByRole('button', { name: 'Change comment color' }));
		for (const color of ['Green', 'Blue', 'Yellow', 'Red']) {
			const item = await screen.findByRole('menuitem', { name: color });
			expect(item.textContent).toBe('');
			expect(item.querySelector('span')).not.toBeNull();
		}
	}}
>
	<div
		class="flex items-center gap-4 rounded-xl border border-surface-300-700 bg-surface-50-950 p-4"
	>
		<TonePicker
			value="info"
			choices={['good', 'info', 'note', 'improve']}
			meaning="decorative"
			onchange={() => undefined}
		/>
	</div>
</Story>
