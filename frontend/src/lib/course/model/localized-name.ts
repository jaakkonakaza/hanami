export const localizedName = (rawName: string): Record<string, string> => {
	const names: Record<string, string> = {};
	for (const match of rawName.matchAll(/\|([^:]+):([^|]+)(?=\||$)/g)) {
		const [, language, value] = match;
		names[language] = value;
	}

	const fallback = names.en ?? names.fi ?? Object.values(names)[0] ?? rawName;
	names.en ??= fallback;
	names.fi ??= names.en;
	return names;
};
