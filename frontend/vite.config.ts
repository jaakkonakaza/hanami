import { paraglideVitePlugin } from '@inlang/paraglide-js';
import devtoolsJson from 'vite-plugin-devtools-json';
import tailwindcss from '@tailwindcss/vite';
import { sveltekit } from '@sveltejs/kit/vite';
import { defineConfig } from 'vitest/config';
import type { BrowserCommand } from 'vitest/node';
import { playwright } from '@vitest/browser-playwright';
import { storybookTest } from '@storybook/addon-vitest/vitest-plugin';
import { fileURLToPath } from 'node:url';
import type { WorkspaceNavbarViewModel } from './src/lib/navbar/workspace-navbar';
const isolatedTestOxcOptions = {
	typescript: {},
	tsconfig: false
};
const maxTestWorkers = process.env.CI ? 2 : 5;

type NavbarHydrationHarnesses = {
	workspaceNavbars: Record<WorkspaceNavbarKind, string>;
};

type WorkspaceNavbarKind = WorkspaceNavbarViewModel['kind'];
const workspaceNavbarKindCoverage = {
	review: true,
	'grading-submissions': true,
	'rubric-editor': true,
	'grading-workspace': true,
	'course-settings': true,
	'new-course': true,
	'code-question': true,
	'staff-feedback': true
} satisfies Record<WorkspaceNavbarKind, true>;
const workspaceNavbarKinds = Object.keys(workspaceNavbarKindCoverage) as WorkspaceNavbarKind[];

let navbarHydrationHarnesses: Promise<NavbarHydrationHarnesses> | undefined;
const renderNavbarHydrationHarnesses: BrowserCommand<[], NavbarHydrationHarnesses> = ({
	project
}) => {
	navbarHydrationHarnesses ??= Promise.all([
		project.vite.ssrLoadModule('svelte/server'),
		project.vite.ssrLoadModule('/src/lib/navbar/WorkspaceNavbarPresenterTestHarness.svelte')
	]).then(async ([{ render }, workspaceNavbar]) => {
		const workspaceNavbars = Object.fromEntries(
			await Promise.all(
				workspaceNavbarKinds.map(async (kind) => [
					kind,
					(await render(workspaceNavbar.default, { props: { kind } })).body
				])
			)
		) as Record<WorkspaceNavbarKind, string>;
		return { workspaceNavbars };
	});
	return navbarHydrationHarnesses;
};

export default defineConfig({
	build: {
		chunkSizeWarningLimit: 500,
		rolldownOptions: { checks: { pluginTimings: false } }
	},
	plugins: [
		tailwindcss(),
		sveltekit(),
		devtoolsJson(),
		paraglideVitePlugin({
			project: './project.inlang',
			outdir: './src/lib/paraglide'
		})
	],
	...(process.env.VITEST
		? {
				oxc: isolatedTestOxcOptions,
				optimizeDeps: {
					rolldownOptions: { tsconfig: false },
					// Browser tests enter through files that the normal HTML crawl does not
					// see. Scan test source up front to prevent mid-run optimizer reloads.
					entries: ['src/**/*.{svelte,ts}'],
					include: [
						'@lucide/svelte/icons/cable',
						'@lucide/svelte/icons/circle-user',
						'@lucide/svelte/icons/code',
						'@lucide/svelte/icons/files',
						'@lucide/svelte/icons/move',
						'@lucide/svelte/icons/panel-right',
						'@lucide/svelte/icons/tags',
						'@lucide/svelte/icons/text-quote',
						'@lucide/svelte/icons/users-round',
						'bind-event-listener',
						'highlight.js/lib/core',
						'storybook/theming'
					]
				}
			}
		: {}),
	server: {
		allowedHosts: ['localhost', '127.0.0.1', '0.0.0.0', 'pro.koi-godzilla.ts.net'],
		// Docker development needs the host-mapped HMR port and polling for the
		// macOS bind mount. Native `bun dev` does not need these settings.
		...(process.env.DOCKER_DEV
			? {
					hmr: { clientPort: Number(process.env.FRONTEND_PORT ?? 3000) },
					watch: { usePolling: true }
				}
			: {})
	},
	test: {
		setupFiles: ['./src/test-setup.ts'],
		projects: [
			{
				extends: true,
				cacheDir: 'node_modules/.cache/vite-unit',
				test: {
					name: 'unit',
					include: ['src/**/*.test.ts'],
					exclude: ['src/**/*.browser.test.ts'],
					environment: 'node',
					maxWorkers: maxTestWorkers,
					sequence: { groupOrder: 0 },
					server: {
						deps: {
							// Generated SvelteKit modules live under node_modules/.cache and
							// still need Vite's Svelte transform in node-based unit tests.
							inline: [/node_modules\/\.cache\/svelte-kit-/]
						}
					}
				}
			},
			{
				extends: true,
				cacheDir: 'node_modules/.cache/vite-browser',
				test: {
					name: 'browser',
					include: ['src/**/*.browser.test.ts'],
					maxWorkers: maxTestWorkers,
					sequence: { groupOrder: 0 },
					retry: 0,
					browser: {
						enabled: true,
						headless: true,
						api: { port: 63315 },
						trace: 'off',
						provider: playwright(),
						commands: { renderNavbarHydrationHarnesses },
						instances: [{ browser: 'chromium' }]
					}
				}
			},
			{
				extends: true,
				cacheDir: 'node_modules/.cache/vite-webkit',
				test: {
					name: 'browser-webkit',
					// WebKit's selection, focus, and compositing behavior genuinely
					// differs from Chromium's; rerun the suites that exercise them.
					// WebKit is the slowest engine and shares the machine with the
					// storybook projects, so the heaviest workflow tests need more
					// than the browser-mode default test timeout.
					testTimeout: 30_000,
					include: [
						'src/lib/editor/Editor.browser.test.ts',
						'src/lib/workspace/ConfigurationWorkspace.browser.test.ts',
						'src/lib/files/CodeBlock.editing.browser.test.ts',
						'src/lib/files/CodeBlock.selection.browser.test.ts',
						'src/lib/grading/workspace-ui/apply-controller.svelte.browser.test.ts',
						'src/lib/grading/workspace-ui/assessment-state.svelte.browser.test.ts',
						'src/routes/**/review-workspace-interactions.browser.test.ts'
					],
					maxWorkers: 1,
					sequence: { groupOrder: 1 },
					retry: 0,
					browser: {
						enabled: true,
						headless: true,
						api: { port: 63316 },
						trace: 'off',
						provider: playwright(),
						instances: [{ browser: 'webkit' }]
					}
				}
			},
			{
				extends: true,
				cacheDir: 'node_modules/.cache/vite-storybook-light',
				plugins: [
					storybookTest({
						configDir: fileURLToPath(new URL('./.storybook', import.meta.url)),
						initialGlobals: { theme: 'light' }
					})
				],
				test: {
					name: 'storybook',
					maxWorkers: 1,
					sequence: { groupOrder: 1 },
					retry: 0,
					browser: {
						enabled: true,
						headless: true,
						api: { port: 63317 },
						trace: 'off',
						provider: playwright(),
						instances: [{ browser: 'chromium' }]
					}
				}
			},
			{
				extends: true,
				cacheDir: 'node_modules/.cache/vite-storybook-dark',
				plugins: [
					storybookTest({
						configDir: fileURLToPath(new URL('./.storybook', import.meta.url)),
						initialGlobals: { theme: 'dark' }
					})
				],
				test: {
					name: 'storybook-dark',
					maxWorkers: 1,
					sequence: { groupOrder: 1 },
					retry: 0,
					browser: {
						enabled: true,
						headless: true,
						api: { port: 63318 },
						trace: 'off',
						provider: playwright(),
						instances: [{ browser: 'chromium' }]
					}
				}
			}
		]
	}
});
