import type { StorybookConfig } from '@storybook/sveltekit';
import { mergeConfig } from 'vite';
import { fileURLToPath } from 'node:url';

const remoteMock = fileURLToPath(new URL('./mocks/remote-mock.ts', import.meta.url));
const publicEnvMock = fileURLToPath(new URL('./mocks/public-env.ts', import.meta.url));

const config: StorybookConfig = {
	stories: ['../src/**/*.mdx', '../src/**/*.stories.svelte'],
	addons: [
		'@storybook/addon-svelte-csf',
		'@storybook/addon-vitest',
		'@storybook/addon-a11y',
		'@storybook/addon-docs',
		'@storybook/addon-themes'
	],
	framework: '@storybook/sveltekit',
	viteFinal: async (config) =>
		mergeConfig(config, {
			plugins: [
				{
					name: 'storybook-remote-mocks',
					enforce: 'pre',
					resolveId(id) {
						if (id === '$app/env/public') return publicEnvMock;
						if (id === '\0virtual:__sveltekit/env/public/client') return publicEnvMock;
						return id.endsWith('.remote') ? remoteMock : null;
					},
					load(id) {
						if (id.includes('__sveltekit/env/public/client')) {
							return "export const PUBLIC_TIME_ZONE = 'Europe/Helsinki';";
						}
					}
				}
			],
			build: {
				chunkSizeWarningLimit: 900,
				rolldownOptions: { checks: { pluginTimings: false } }
			}
		})
};

export default config;
