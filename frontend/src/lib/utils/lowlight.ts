import type { LanguageFn } from 'highlight.js';
import { createLowlight } from 'lowlight';
import { escapeHtml } from '$lib/utils/html';

type LanguageModule = { default: LanguageFn };

const languageModules: Readonly<Record<string, () => Promise<LanguageModule>>> = {
	bash: () => import('highlight.js/lib/languages/bash'),
	c: () => import('highlight.js/lib/languages/c'),
	cpp: () => import('highlight.js/lib/languages/cpp'),
	csharp: () => import('highlight.js/lib/languages/csharp'),
	css: () => import('highlight.js/lib/languages/css'),
	dockerfile: () => import('highlight.js/lib/languages/dockerfile'),
	dos: () => import('highlight.js/lib/languages/dos'),
	fortran: () => import('highlight.js/lib/languages/fortran'),
	go: () => import('highlight.js/lib/languages/go'),
	ini: () => import('highlight.js/lib/languages/ini'),
	java: () => import('highlight.js/lib/languages/java'),
	javascript: () => import('highlight.js/lib/languages/javascript'),
	json: () => import('highlight.js/lib/languages/json'),
	kotlin: () => import('highlight.js/lib/languages/kotlin'),
	lisp: () => import('highlight.js/lib/languages/lisp'),
	lua: () => import('highlight.js/lib/languages/lua'),
	makefile: () => import('highlight.js/lib/languages/makefile'),
	markdown: () => import('highlight.js/lib/languages/markdown'),
	objectivec: () => import('highlight.js/lib/languages/objectivec'),
	perl: () => import('highlight.js/lib/languages/perl'),
	php: () => import('highlight.js/lib/languages/php'),
	plaintext: () => import('highlight.js/lib/languages/plaintext'),
	python: () => import('highlight.js/lib/languages/python'),
	ruby: () => import('highlight.js/lib/languages/ruby'),
	rust: () => import('highlight.js/lib/languages/rust'),
	scala: () => import('highlight.js/lib/languages/scala'),
	sql: () => import('highlight.js/lib/languages/sql'),
	swift: () => import('highlight.js/lib/languages/swift'),
	typescript: () => import('highlight.js/lib/languages/typescript'),
	verilog: () => import('highlight.js/lib/languages/verilog'),
	xml: () => import('highlight.js/lib/languages/xml'),
	yaml: () => import('highlight.js/lib/languages/yaml')
};

const HIGHLIGHT_JS_LANGUAGE: Readonly<Record<string, string>> = {
	'angular-html': 'xml',
	'angular-ts': 'typescript',
	astro: 'xml',
	bat: 'dos',
	blade: 'php-template',
	docker: 'dockerfile',
	dotenv: 'ini',
	'emacs-lisp': 'lisp',
	'fortran-fixed-form': 'fortran',
	'fortran-free-form': 'fortran',
	'glimmer-js': 'javascript',
	'glimmer-ts': 'typescript',
	'html-derivative': 'xml',
	make: 'makefile',
	'objective-c': 'objectivec',
	'objective-cpp': 'objectivec',
	shellscript: 'bash',
	svelte: 'xml',
	'system-verilog': 'verilog',
	vue: 'xml',
	'vue-html': 'xml'
};

const LANGUAGE_ALIASES: Readonly<Record<string, readonly string[]>> = {
	cpp: ['c++'],
	csharp: ['cs'],
	javascript: ['js', 'mjs', 'cjs'],
	markdown: ['md'],
	'objective-c': ['objc'],
	shellscript: ['bash', 'sh', 'shell', 'zsh'],
	typescript: ['ts'],
	yaml: ['yml']
};

export const lowlight = createLowlight();

const languageLoads = new Map<string, Promise<void>>();

function languageIsAllowed(language: string, allowedLanguages: readonly string[]): boolean {
	return allowedLanguages.some(
		(allowed) => allowed === language || LANGUAGE_ALIASES[allowed]?.includes(language)
	);
}

async function loadLowlightLanguage(language: string): Promise<void> {
	let load = languageLoads.get(language);
	if (!load) {
		load = (async () => {
			const moduleName = HIGHLIGHT_JS_LANGUAGE[language] ?? language;
			const importLanguage = languageModules[moduleName] ?? languageModules.plaintext;
			const { default: grammar } = await importLanguage();
			lowlight.register(language, grammar);
			const aliases = LANGUAGE_ALIASES[language];
			if (aliases) lowlight.registerAlias(language, aliases);
		})();
		languageLoads.set(language, load);
	}
	try {
		await load;
	} catch (error) {
		languageLoads.delete(language);
		throw error;
	}
}

export async function loadLowlightLanguages(languages: readonly string[]): Promise<void> {
	await Promise.all([...new Set(languages)].map(loadLowlightLanguage));
}

type HastNode = {
	type: string;
	value?: string;
	properties?: { className?: string[] };
	children?: HastNode[];
};

function hastToSafeHtml(node: HastNode): string {
	if (node.type === 'text') return escapeHtml(node.value ?? '');
	const children = (node.children ?? []).map(hastToSafeHtml).join('');
	if (node.type !== 'element') return children;
	const classes = (node.properties?.className ?? [])
		.filter((name) => /^hljs[-\w]*$/.test(name))
		.join(' ');
	return `<span${classes ? ` class="${classes}"` : ''}>${children}</span>`;
}

export function highlightCodeHtml(
	code: string,
	language: string,
	allowedLanguages?: readonly string[]
): string {
	const canHighlight =
		language !== '' &&
		lowlight.registered(language) &&
		(allowedLanguages === undefined || languageIsAllowed(language, allowedLanguages));
	if (!canHighlight) return escapeHtml(code);
	const tree = lowlight.highlight(language, code);
	return tree.children.map((node) => hastToSafeHtml(node as HastNode)).join('');
}

const LANGUAGE_LABELS: Readonly<Record<string, string>> = {
	c: 'C',
	cpp: 'C++',
	csharp: 'C#',
	css: 'CSS',
	html: 'HTML',
	javascript: 'JavaScript',
	json: 'JSON',
	json5: 'JSON5',
	jsonc: 'JSON with Comments',
	jsx: 'JSX',
	php: 'PHP',
	sql: 'SQL',
	svelte: 'Svelte',
	tsx: 'TSX',
	typescript: 'TypeScript',
	xml: 'XML',
	yaml: 'YAML'
};

export function highlightLanguageLabel(language: string): string {
	return (
		LANGUAGE_LABELS[language] ??
		language
			.split('-')
			.map((part) => part.charAt(0).toUpperCase() + part.slice(1))
			.join(' ')
	);
}
