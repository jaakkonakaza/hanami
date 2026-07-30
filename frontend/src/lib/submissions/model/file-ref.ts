export type FileRef = {
	weekId: number;
	module: string;
	filename: string;
	exerciseId: number;
	submissionId: number;
};

export type FileLocator = {
	weekId: number;
	module: string;
	filename: string;
	exerciseId?: number | null;
};

function positiveSafeId(value: number, label: string): number {
	if (!Number.isSafeInteger(value) || value <= 0) throw new Error(`Invalid ${label}`);
	return value;
}

function parsedPositiveSafeId(value: string, label: string): number {
	if (!/^[1-9]\d*$/.test(value)) throw new Error(`Invalid ${label}`);
	return positiveSafeId(Number(value), label);
}

const MAX_FILE_KEY_CHARS = 2_048;
const encodedComponentSource = String.raw`(?:[A-Za-z0-9._~-]|%[0-9A-F]{2})+`;
const fileBaseIdPattern = new RegExp(
	`^([1-9]\\d*)/(${encodedComponentSource})/(${encodedComponentSource})$`
);
const fileKeyPattern = new RegExp(
	`^([1-9]\\d*)/(${encodedComponentSource})/(${encodedComponentSource})@([1-9]\\d*):([1-9]\\d*)$`
);
const additionallyEscapedComponentCharacterPattern = /[!'()*]/g;

function hasUnsafePathCharacter(value: string): boolean {
	for (const character of value) {
		const codePoint = character.codePointAt(0) ?? 0;
		if (character === '\\' || codePoint <= 0x1f || (codePoint >= 0x7f && codePoint <= 0x9f)) {
			return true;
		}
	}
	return false;
}

function validPath(value: string, label: string): string {
	if (
		value.length === 0 ||
		hasUnsafePathCharacter(value) ||
		value.split('/').some((segment) => segment.length === 0 || segment === '.' || segment === '..')
	) {
		throw new Error(`Invalid ${label}`);
	}
	return value;
}

function encodeComponent(value: string, label: string): string {
	const valid = validPath(value, label);
	try {
		return encodeURIComponent(valid).replace(
			additionallyEscapedComponentCharacterPattern,
			(character) => `%${character.charCodeAt(0).toString(16).toUpperCase()}`
		);
	} catch {
		throw new Error(`Invalid ${label}`);
	}
}

function decodeComponent(value: string, label: string): string {
	let decoded: string;
	try {
		decoded = decodeURIComponent(value);
	} catch {
		throw new Error(`Invalid ${label}`);
	}
	if (encodeComponent(decoded, label) !== value) throw new Error(`Invalid ${label}`);
	return decoded;
}

function validKeyLength(value: string, label: string): string {
	if (value.length > MAX_FILE_KEY_CHARS) throw new Error(`Invalid ${label}`);
	return value;
}

export const fileBaseId = (ref: Pick<FileLocator, 'weekId' | 'module' | 'filename'>): string =>
	validKeyLength(
		`${positiveSafeId(ref.weekId, 'week id')}/${encodeComponent(
			ref.module,
			'module'
		)}/${encodeComponent(ref.filename, 'filename')}`,
		'file base id'
	);

export const fileKey = (ref: FileRef): string =>
	validKeyLength(
		`${fileBaseId(ref)}@${positiveSafeId(ref.exerciseId, 'exercise id')}:${positiveSafeId(
			ref.submissionId,
			'submission id'
		)}`,
		'file key'
	);

export const parseFileKey = (key: string): FileRef => {
	const match = key.length <= MAX_FILE_KEY_CHARS ? fileKeyPattern.exec(key) : null;
	if (!match) throw new Error(`Invalid file key: ${key}`);
	try {
		return {
			weekId: parsedPositiveSafeId(match[1], 'week id'),
			module: decodeComponent(match[2], 'module'),
			filename: decodeComponent(match[3], 'filename'),
			exerciseId: parsedPositiveSafeId(match[4], 'exercise id'),
			submissionId: parsedPositiveSafeId(match[5], 'submission id')
		};
	} catch {
		throw new Error(`Invalid file key: ${key}`);
	}
};

export const parseBaseId = (id: string): FileLocator => {
	const match = id.length <= MAX_FILE_KEY_CHARS ? fileBaseIdPattern.exec(id) : null;
	if (!match) throw new Error(`Invalid file base id: ${id}`);
	try {
		return {
			weekId: parsedPositiveSafeId(match[1], 'week id'),
			module: decodeComponent(match[2], 'module'),
			filename: decodeComponent(match[3], 'filename')
		};
	} catch {
		throw new Error(`Invalid file base id: ${id}`);
	}
};

export const pin = (locator: FileLocator, exerciseId: number, submissionId: number): FileRef => ({
	weekId: positiveSafeId(locator.weekId, 'week id'),
	module: validPath(locator.module, 'module'),
	filename: validPath(locator.filename, 'filename'),
	exerciseId: positiveSafeId(exerciseId, 'exercise id'),
	submissionId: positiveSafeId(submissionId, 'submission id')
});
