import { DocsContainer } from '@storybook/addon-docs/blocks';
import { themes } from 'storybook/theming';

export function ThemedDocsContainer(props: Parameters<typeof DocsContainer>[0]) {
	const [story] = props.context.componentStories();
	const mode = story ? props.context.getStoryContext(story).globals.theme : 'light';

	return DocsContainer({
		...props,
		theme: mode === 'dark' ? themes.dark : themes.light
	});
}
