<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, fn, screen } from 'storybook/test';
	import CodeLanguageCombobox from './CodeLanguageCombobox.svelte';

	const selectLanguage = fn();

	const { Story } = defineMeta({
		title: 'Editor/Code language combobox',
		component: CodeLanguageCombobox,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Selects the syntax language for code blocks and source editors from the languages enabled for the course. Use SingleSelectCombobox for other choices.'
				}
			}
		},
		args: {
			languages: ['kotlin', 'python', 'typescript', 'typst'],
			defaultCodeLanguage: 'kotlin',
			setCodeLanguage: () => undefined,
			class: 'w-64 max-w-[90vw]'
		}
	});
</script>

<Story name="Course language set" />

<Story
	name="Large language set"
	args={{
		languages: [
			'bash',
			'c',
			'cpp',
			'css',
			'go',
			'java',
			'javascript',
			'json',
			'kotlin',
			'python',
			'rust',
			'typescript'
		],
		defaultCodeLanguage: 'typescript'
	}}
/>

<Story
	name="Filtered selection interaction"
	args={{ setCodeLanguage: selectLanguage }}
	tags={['interactive']}
	play={async ({ canvas, userEvent }) => {
		const input = canvas.getByRole('combobox', { name: 'Choose a language…' });
		await userEvent.click(input);
		await expect(await screen.findByRole('option', { name: 'Kotlin' })).toBeVisible();
		expect(screen.queryByRole('option', { name: 'Java' })).toBeNull();
		await userEvent.clear(input);
		await userEvent.type(input, 'py');
		await expect(await screen.findByRole('option', { name: 'Python' })).toBeVisible();
		expect(screen.queryByRole('option', { name: 'Kotlin' })).toBeNull();
		await userEvent.click(screen.getByRole('option', { name: 'Python' }));
		await expect(selectLanguage).toHaveBeenCalledWith('python');

		await userEvent.click(input);
		await userEvent.clear(input);
		await userEvent.type(input, 'typs');
		await expect(await screen.findByRole('option', { name: 'Typst' })).toBeVisible();
		await userEvent.keyboard('{ArrowDown}{Enter}');
		await expect(selectLanguage).toHaveBeenCalledWith('typst');
	}}
/>
