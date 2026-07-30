/** Metadata returned by A+ for a user-tag slug assigned to a course participant. */
export type AplusUserTag = {
	slug: string;
	name: string;
	description: string;
	color: string;
	fontWhite: boolean;
};

export type AplusUserTagColors = {
	backgroundColor: string;
	textColor: string;
};

export const APLUS_USER_TAG_PILL_FALLBACK = 'var(--color-surface-300)';
export const APLUS_USER_TAG_DOT_FALLBACK = 'var(--color-surface-400)';
export const APLUS_USER_TAG_TEXT_FALLBACK = 'var(--color-surface-900)';

export function aplusUserTagColors(
	tag: AplusUserTag | null | undefined,
	backgroundFallback = APLUS_USER_TAG_PILL_FALLBACK
): AplusUserTagColors {
	if (!tag) {
		return {
			backgroundColor: backgroundFallback,
			textColor: APLUS_USER_TAG_TEXT_FALLBACK
		};
	}

	return {
		backgroundColor: tag.color.trim() || backgroundFallback,
		textColor: tag.fontWhite ? '#fff' : '#000'
	};
}
