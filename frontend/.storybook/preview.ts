import type { Preview, Renderer } from '@storybook/sveltekit';
import { withThemeByDataAttribute } from '@storybook/addon-themes';
import { setLocale } from '$lib/paraglide/runtime';
import { ThemedDocsContainer } from './ThemedDocsContainer';
import '../src/app.css';

if (typeof document !== 'undefined') {
	document.documentElement.dataset.theme = 'hanami';
	document.documentElement.dataset.codeThemeMode = 'system';
	document.documentElement.dataset.codeLightTheme = 'github-light';
	document.documentElement.dataset.codeDarkTheme = 'github-dark';
}

function normalizeInstrumentedFocus() {
	const descriptor = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'focus');
	if (!descriptor?.get) return;

	const focus = descriptor.get.call(
		document.createElement('div')
	) as typeof HTMLElement.prototype.focus;
	Object.defineProperty(HTMLElement.prototype, 'focus', {
		configurable: true,
		writable: true,
		value: focus
	});
}

const preview: Preview = {
	loaders: [
		async ({ globals }) => {
			normalizeInstrumentedFocus();
			const locale = globals.locale === 'fi' ? 'fi' : 'en';
			await setLocale(locale, { reload: false });
			document.documentElement.lang = locale;
		}
	],
	decorators: [
		withThemeByDataAttribute<Renderer>({
			themes: { light: 'light', dark: 'dark' },
			defaultTheme: 'light',
			attributeName: 'data-mode'
		})
	],
	globalTypes: {
		locale: {
			description: 'Interface language',
			toolbar: {
				icon: 'globe',
				items: [
					{ value: 'en', title: 'English' },
					{ value: 'fi', title: 'Suomi' }
				],
				dynamicTitle: true
			}
		}
	},
	initialGlobals: {
		locale: 'en',
		theme: 'light'
	},
	parameters: {
		options: {
			storySort: {
				method: 'alphabetical',
				order: [
					'Introduction',
					'Patterns',
					'Components',
					'Editor',
					'Annotations',
					'Files',
					'Static code',
					'A+',
					'Course',
					'Review',
					'Feedback',
					'Code questions',
					'Grading',
					'Settings',
					'Navbar',
					'Auth',
					'*'
				]
			}
		},
		docs: {
			container: ThemedDocsContainer
		},
		controls: {
			matchers: {
				color: /(background|color)$/i,
				date: /Date$/i
			}
		},
		a11y: {
			test: 'error'
		}
	}
};

export default preview;
