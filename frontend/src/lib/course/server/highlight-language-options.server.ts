import { bundledLanguagesInfo } from 'shiki/langs';

export const highlightLanguageOptions = bundledLanguagesInfo
	.map((language) => ({
		value: language.id,
		label: language.name,
		description: [language.id, ...(language.aliases ?? [])].join(', ')
	}))
	.sort((a, b) => a.label.localeCompare(b.label));
