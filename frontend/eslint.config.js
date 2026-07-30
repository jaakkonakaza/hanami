import { fileURLToPath } from 'node:url';
import { includeIgnoreFile } from '@eslint/compat';
import oxlint from 'eslint-plugin-oxlint';
import svelte from 'eslint-plugin-svelte';
import tailwindcss from 'eslint-plugin-tailwindcss';
import { defineConfig } from 'eslint/config';
import ts from 'typescript-eslint';
import svelteConfig from './svelte.config.js';

const gitignorePath = fileURLToPath(new URL('./.gitignore', import.meta.url));
const svelteFiles = ['**/*.svelte', '**/*.svelte.{ts,js}'];
const sourceFiles = ['src/**/*.{svelte,ts,js}'];

export default defineConfig(
	includeIgnoreFile(gitignorePath),
	{
		ignores: ['src/lib/server/generated/**']
	},
	...svelte.configs.recommended,
	{
		rules: {
			// resolve() guards against a configured base path; this app deploys at the
			// domain root and links with plain hrefs throughout.
			'svelte/no-navigation-without-resolve': 'off',
			'svelte/button-has-type': 'error',
			'svelte/no-dynamic-slot-name': 'error',
			'svelte/no-ignored-unsubscribe': 'error',
			'svelte/no-nested-style-tag': 'error',
			'svelte/no-target-blank': 'error',
			'svelte/no-top-level-browser-globals': 'error',
			'svelte/prefer-const': 'error',
			'svelte/prefer-derived-over-derived-by': 'error',
			'svelte/valid-compile': 'error',
			'svelte/valid-style-parse': 'error'
		}
	},
	{
		files: ['src/lib/files/CodeBlock.svelte'],
		rules: {
			// Whitespace inside the <pre> overlay is semantic; explicit {' '} mustaches
			// keep it visible and protect it from formatters.
			'svelte/no-useless-mustaches': 'off'
		}
	},
	{
		files: ['src/lib/review/history.svelte.ts', 'src/lib/review/review-state.svelte.ts'],
		rules: {
			'svelte/prefer-svelte-reactivity': 'off'
		}
	},
	{
		files: svelteFiles,
		languageOptions: {
			parserOptions: {
				extraFileExtensions: ['.svelte'],
				parser: ts.parser,
				svelteConfig
			}
		}
	},
	{
		files: ['src/**/*.ts'],
		languageOptions: {
			parser: ts.parser
		}
	},
	{
		files: sourceFiles,
		plugins: {
			tailwindcss
		},
		settings: {
			tailwindcss: {
				callees: ['cn'],
				attributes: [
					'class',
					'bodyClass',
					'comboboxClass',
					'contentClass',
					'controlClass',
					'footerClass',
					'headerClass',
					'indicatorClass',
					'inputClass',
					'labelClass',
					'panelClass',
					'positionerClass',
					'triggerClass'
				],
				cssConfigPath: './src/app.css'
			}
		},
		rules: {
			...tailwindcss.configs.recommended.rules,
			'tailwindcss/classnames-order': 'error',
			'tailwindcss/enforces-negative-arbitrary-values': 'error',
			'tailwindcss/enforces-shorthand': 'error',
			'tailwindcss/important-modifier-suffix': 'error',
			'tailwindcss/no-contradicting-classname': 'error',
			'tailwindcss/no-custom-classname': 'off',
			'tailwindcss/no-unnecessary-arbitrary-value': 'error'
		}
	},
	...oxlint.buildFromOxlintConfigFile('./.oxlintrc.json')
);
