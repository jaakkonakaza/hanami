import {
	bundledLanguagesInfo,
	createHighlighter,
	type BundledLanguage,
	type ThemedTokenWithVariants
} from 'shiki';
import type { HighlightLine, HighlightStyle, LineData } from '$lib/files/highlight-model';

const CANONICAL_LANGUAGE = new Map<string, BundledLanguage>();
const LANGUAGE_INFO = new Map(
	bundledLanguagesInfo.map((language) => [language.id as BundledLanguage, language] as const)
);
for (const language of bundledLanguagesInfo) {
	CANONICAL_LANGUAGE.set(language.id, language.id as BundledLanguage);
	for (const alias of language.aliases ?? []) {
		CANONICAL_LANGUAGE.set(alias, language.id as BundledLanguage);
	}
}
CANONICAL_LANGUAGE.set('sc', 'scala');

const FILE_TYPE_OVERRIDES: Partial<Record<BundledLanguage, readonly string[]>> = {
	c: ['h'],
	cpp: ['cc', 'cp', 'cxx', 'c++', 'hh', 'hpp', 'hxx', 'h++', 'ipp', 'inl', 'tcc'],
	'objective-c': ['m'],
	'objective-cpp': ['mm']
};

export function normalizeHighlightLanguage(lang: string): BundledLanguage | 'text' {
	return CANONICAL_LANGUAGE.get(lang.trim().toLowerCase()) ?? 'text';
}

let highlighterPromise: ReturnType<typeof createHighlighter> | null = null;
const languageLoads = new Map<BundledLanguage, Promise<void>>();
const grammarFileTypeLoads = new Map<BundledLanguage, Promise<readonly string[]>>();

async function getHighlighter(language: BundledLanguage | 'text') {
	if (!highlighterPromise) {
		highlighterPromise = createHighlighter({
			themes: [
				'vitesse-black',
				'vitesse-light',
				'github-dark',
				'github-light',
				'catppuccin-latte',
				'catppuccin-mocha'
			],
			langs: []
		});
	}
	const highlighter = await highlighterPromise;
	if (language === 'text' || highlighter.getLoadedLanguages().includes(language)) {
		return highlighter;
	}
	let load = languageLoads.get(language);
	if (!load) {
		load = highlighter.loadLanguage(language).then(() => undefined);
		languageLoads.set(language, load);
	}
	try {
		await load;
	} catch (error) {
		languageLoads.delete(language);
		throw error;
	}
	return highlighter;
}

function matchesFilename(filename: string, pattern: string): boolean {
	const normalizedPattern = pattern.toLowerCase();
	const basename = filename.split('/').at(-1) ?? '';
	const extension = basename.split('.').at(-1) ?? '';
	return (
		basename === normalizedPattern ||
		extension === normalizedPattern ||
		filename === normalizedPattern ||
		filename.endsWith(`/${normalizedPattern}`)
	);
}

function immediateFileTypes(language: BundledLanguage): readonly string[] {
	const info = LANGUAGE_INFO.get(language);
	return [language, ...(info?.aliases ?? []), ...(FILE_TYPE_OVERRIDES[language] ?? [])];
}

async function grammarFileTypes(language: BundledLanguage): Promise<readonly string[]> {
	let load = grammarFileTypeLoads.get(language);
	if (!load) {
		load = LANGUAGE_INFO.get(language)!
			.import()
			.then(({ default: registrations }) => {
				return (
					registrations.find((registration) => registration.name === language)?.fileTypes ?? []
				);
			});
		grammarFileTypeLoads.set(language, load);
	}
	try {
		return await load;
	} catch (error) {
		grammarFileTypeLoads.delete(language);
		throw error;
	}
}

export async function langForFilename(
	filename: string,
	configuredLanguages: readonly string[]
): Promise<string> {
	const normalizedFilename = filename.replaceAll('\\', '/').toLowerCase();
	const configured = [
		...new Set(
			configuredLanguages.flatMap((language) => {
				const canonical = CANONICAL_LANGUAGE.get(language);
				return canonical ? [canonical] : [];
			})
		)
	];
	const basename = normalizedFilename.split('/').at(-1) ?? '';
	const extension = basename.split('.').at(-1) ?? '';
	for (const candidate of [basename, extension]) {
		const language = CANONICAL_LANGUAGE.get(candidate);
		if (language && configured.includes(language)) return language;
	}
	for (const language of configured) {
		if (
			immediateFileTypes(language).some((fileType) => matchesFilename(normalizedFilename, fileType))
		) {
			return language;
		}
	}
	for (const language of configured) {
		if (
			(await grammarFileTypes(language)).some((fileType) =>
				matchesFilename(normalizedFilename, fileType)
			)
		) {
			return language;
		}
	}
	return 'text';
}

function paletteHash(styles: readonly HighlightStyle[]): string {
	let hash = 0x811c9dc5;
	for (const char of JSON.stringify(styles)) {
		hash = Math.imul(hash ^ char.charCodeAt(0), 0x01000193);
	}
	return (hash >>> 0).toString(36);
}

export async function highlightToLines({
	code,
	lang,
	unchangedLines = []
}: {
	code: string;
	lang: string;
	unchangedLines?: number[];
}): Promise<LineData> {
	const language = normalizeHighlightLanguage(lang);
	const highlighter = await getHighlighter(language);

	const tokens = highlighter.codeToTokensWithThemes(code, {
		lang: language,
		themes: {
			vitesseLight: 'vitesse-light',
			vitesseDark: 'vitesse-black',
			githubLight: 'github-light',
			githubDark: 'github-dark',
			catppuccinLatte: 'catppuccin-latte',
			catppuccinMocha: 'catppuccin-mocha'
		}
	});

	const unchangedSet = new Set(unchangedLines);

	const palette: HighlightStyle[] = [];
	const styleIndexes = new Map<string, number>();
	const lines = tokens.map((lineTokens: ThemedTokenWithVariants[], i: number): HighlightLine => {
		const highlightedTokens: HighlightLine['tokens'] = [];
		for (const token of lineTokens) {
			const style: HighlightStyle = {
				colorDark: token.variants.vitesseDark.color,
				colorLight: token.variants.vitesseLight.color,
				colorGithubDark: token.variants.githubDark.color,
				colorGithubLight: token.variants.githubLight.color,
				colorCatppuccinLatte: token.variants.catppuccinLatte.color,
				colorCatppuccinMocha: token.variants.catppuccinMocha.color
			};
			const key = JSON.stringify(style);
			let styleIndex = styleIndexes.get(key);
			if (styleIndex === undefined) {
				styleIndex = palette.length;
				styleIndexes.set(key, styleIndex);
				palette.push(style);
			}
			const previous = highlightedTokens.at(-1);
			if (previous?.style === styleIndex) previous.text += token.content;
			else highlightedTokens.push({ text: token.content, style: styleIndex });
		}
		return {
			line: i + 1,
			isTemplate: unchangedSet.has(i),
			tokens: highlightedTokens
		};
	});

	return { paletteId: paletteHash(palette), palette, lines };
}
