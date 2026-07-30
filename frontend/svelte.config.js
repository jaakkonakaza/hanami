import adapter from 'svelte-adapter-bun';
import { vitePreprocess } from '@sveltejs/vite-plugin-svelte';

/** @type {import('@sveltejs/kit').Config} */
const config = {
	preprocess: [vitePreprocess()],
	kit: {
		adapter: adapter(),
		outDir:
			process.env.SVELTE_KIT_OUT_DIR ??
			(process.env.VITEST ? 'node_modules/.cache/svelte-kit-vitest' : '.svelte-kit'),
		// APLUS_URL is runtime configuration. A server hook applies the
		// exact same-origin policy and permits only the signed LTI launch endpoint.
		csrf: { trustedOrigins: ['*'] },
		csp: {
			mode: 'auto',
			directives: {
				'script-src': ['self'],
				'object-src': ['none'],
				'base-uri': ['self'],
				'frame-ancestors': ['none']
			}
		},
		experimental: {
			remoteFunctions: true,
			explicitEnvironmentVariables: true,
			handleRenderingErrors: true
		}
	},
	compilerOptions: {
		experimental: {
			async: true
		}
	}
};

export default config;
