import { describe, expect, it } from 'vitest';
import {
	APLUS_USER_TAG_DOT_FALLBACK,
	APLUS_USER_TAG_PILL_FALLBACK,
	APLUS_USER_TAG_TEXT_FALLBACK,
	aplusUserTagColors,
	type AplusUserTag
} from './user-tags';

const tag: AplusUserTag = {
	slug: 'group-a',
	name: 'Group A',
	description: 'Students in group A',
	color: '#123456',
	fontWhite: true
};

describe('A+ user-tag colors', () => {
	it('uses the A+ background and requested white text', () => {
		expect(aplusUserTagColors(tag)).toEqual({
			backgroundColor: '#123456',
			textColor: '#fff'
		});
	});

	it('uses black text when A+ does not request white', () => {
		expect(aplusUserTagColors({ ...tag, fontWhite: false }).textColor).toBe('#000');
	});

	it('falls back for missing tags and empty A+ colors', () => {
		expect(aplusUserTagColors(undefined)).toEqual({
			backgroundColor: APLUS_USER_TAG_PILL_FALLBACK,
			textColor: APLUS_USER_TAG_TEXT_FALLBACK
		});
		expect(aplusUserTagColors({ ...tag, color: ' ' }, APLUS_USER_TAG_DOT_FALLBACK)).toEqual({
			backgroundColor: APLUS_USER_TAG_DOT_FALLBACK,
			textColor: '#fff'
		});
	});
});
